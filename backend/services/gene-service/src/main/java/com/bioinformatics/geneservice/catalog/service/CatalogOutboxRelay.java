package com.bioinformatics.geneservice.catalog.service;

import com.bioinformatics.geneservice.catalog.entity.CatalogOutbox;
import com.bioinformatics.geneservice.catalog.repository.CatalogOutboxRepository;
import com.bioinformatics.geneservice.config.CatalogOutboxProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Publishes the outbox rows to Kafka (ARCH-002 D4, task 4.7).
 *
 * <p>One transaction per batch: lock the next rows, send them, wait for the broker, then mark them. The locks last
 * until the commit and other instances skip locked rows, so several instances can run at the same time. If the
 * service stops between the acknowledgement and the commit, the rows are sent again (at-least-once delivery).
 *
 * <p>There are two kinds of failure:
 * <ul>
 *   <li>The row is the problem, for example a message over the size limit: it is tried again with a growing wait, and
 *       flagged with {@code failed_at} after {@code max-attempts}. Other proteins are not held up.</li>
 *   <li>Kafka or the database is unavailable: the whole relay waits. This does not count as an attempt, otherwise an
 *       outage of a few minutes would flag good rows.</li>
 * </ul>
 *
 * <p>{@link CatalogMetrics} counts a batch when it commits, so that a batch that is rolled back and sent again is
 * counted once.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class CatalogOutboxRelay {

    private final CatalogOutboxRepository outbox;
    private final CatalogEventPublisher publisher;
    private final TransactionTemplate transactions;
    private final CatalogOutboxProperties properties;
    private final CatalogMetrics metrics;

    // The scheduler never runs two polls at the same time, but it can use another thread for the next one.
    private volatile Instant pausedUntil = Instant.MIN;
    private volatile int outages;

    /**
     * Publishes batches until the backlog is gone or the relay has to wait.
     */
    public void relayPending() {
        if (Instant.now().isBefore(pausedUntil)) {
            return;
        }
        try {
            Batch batch;
            do {
                batch = transactions.execute(_ -> publishBatch());
            } while (batch.isFull() && batch.brokerFailure() == null);

            if (batch.brokerFailure() == null) {
                resume();
            } else {
                pause(batch.brokerFailure());
            }
        } catch (RuntimeException e) {
            pause(e);
        }
    }

    private Batch publishBatch() {
        var batchSize = properties.relay().batchSize();
        var events = outbox.lockNextBatch(Instant.now(), batchSize);
        if (events.isEmpty()) {
            return new Batch(false, null, List.of(), null, List.of(), List.of());
        }

        var published = new ArrayList<CatalogOutbox>(events.size());
        var retried = new ArrayList<CatalogOutbox>();
        var poisoned = new ArrayList<CatalogOutbox>();
        Exception brokerFailure = null;
        for (var delivery : publisher.publish(events)) {
            if (delivery.isPublished()) {
                published.add(delivery.event());
            } else if (delivery.isBrokerFailure()) {
                brokerFailure = delivery.error();
            } else {
                (handleFailure(delivery.event(), delivery.error()) ? poisoned : retried).add(delivery.event());
            }
        }
        var publishedAt = Instant.now();
        if (!published.isEmpty()) {
            outbox.markPublished(published.stream().map(CatalogOutbox::getId).toList(), publishedAt);
        }
        log.debug("[OUTBOX] Published {} of {} row(s)", published.size(), events.size());
        var batch = new Batch(events.size() == batchSize, brokerFailure, published, publishedAt, retried, poisoned);
        CatalogMetrics.afterCommit(() -> record(batch));
        return batch;
    }

    private void record(Batch batch) {
        batch.published().forEach(event -> metrics.recordPublished(event, batch.publishedAt()));
        batch.retried().forEach(event -> metrics.recordPublishFailure(event, false));
        batch.poisoned().forEach(event -> metrics.recordPublishFailure(event, true));
    }

    /**
     * @return whether the relay gave up on the row
     */
    private boolean handleFailure(CatalogOutbox event, Exception error) {
        var relay = properties.relay();
        var now = Instant.now();
        var attempts = event.getAttempts() + 1;
        if (attempts >= relay.maxAttempts()) {
            outbox.markFailed(event.getId(), attempts, error.toString(), now);
            log.error("[OUTBOX] Gave up on row {} ({} {}) after {} attempt(s)",
                    event.getId(), event.getAggregateType(), event.getAggregateId(), attempts, error);
            return true;
        }
        outbox.scheduleRetry(event.getId(), attempts, error.toString(), now.plus(relay.backoffAfter(attempts)));
        log.warn("[OUTBOX] Attempt {} failed for row {} ({} {}): {}",
                attempts, event.getId(), event.getAggregateType(), event.getAggregateId(), error.toString());
        return false;
    }

    private void pause(Exception cause) {
        var failures = outages + 1;
        var wait = properties.relay().backoffAfter(failures);
        outages = failures;
        pausedUntil = Instant.now().plus(wait);
        metrics.recordRelayPause();
        log.warn("[OUTBOX] Relay waits {} after {} failure(s) in a row: {}", wait, failures, cause.toString());
    }

    private void resume() {
        if (outages > 0) {
            log.info("[OUTBOX] Relay works again after {} failure(s)", outages);
            outages = 0;
        }
    }

    /**
     * @param isFull        whether more rows are probably waiting
     * @param brokerFailure why Kafka did not take rows of this batch, or {@code null}
     * @param published     rows acknowledged by Kafka
     * @param publishedAt   when they were marked as published
     * @param retried       rows refused by Kafka that will be tried again
     * @param poisoned      rows refused by Kafka that the relay gave up on
     */
    private record Batch(boolean isFull, Exception brokerFailure, List<CatalogOutbox> published, Instant publishedAt,
                         List<CatalogOutbox> retried, List<CatalogOutbox> poisoned) {
    }
}
