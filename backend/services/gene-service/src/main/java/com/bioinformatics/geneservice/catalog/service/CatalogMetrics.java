package com.bioinformatics.geneservice.catalog.service;

import com.bioinformatics.geneservice.catalog.entity.CatalogOutbox;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.TimeGauge;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.TimeUnit;

/**
 * Meters of the catalog outbox and of the chunk merge (ARCH-002 task 4.11).
 *
 * <table>
 *   <caption>Meters</caption>
 *   <tr><th>Name</th><th>Type</th><th>Tags</th><th>Meaning</th></tr>
 *   <tr><td>{@value #BACKLOG}</td><td>gauge</td><td></td>
 *       <td>Rows waiting to be published, retries included, poison rows excluded</td></tr>
 *   <tr><td>{@value #OLDEST_AGE}</td><td>gauge, seconds</td><td></td>
 *       <td>Age of the oldest of these rows; 0 without a backlog</td></tr>
 *   <tr><td>{@value #POISON}</td><td>gauge</td><td></td>
 *       <td>Rows the relay gave up on ({@code failed_at}); they stay until someone handles them</td></tr>
 *   <tr><td>{@value #PUBLISHED}</td><td>counter</td><td>{@code topic}</td><td>Rows acknowledged by Kafka</td></tr>
 *   <tr><td>{@value #PUBLISH_DELAY}</td><td>timer</td><td>{@code topic}</td>
 *       <td>From the event to the acknowledgement (AC-5: p95 ≤ 5 s in steady state)</td></tr>
 *   <tr><td>{@value #PUBLISH_FAILURES}</td><td>counter</td><td>{@code topic}, {@code outcome}</td>
 *       <td>Rows refused because of their content: {@code retry} or {@code poison}</td></tr>
 *   <tr><td>{@value #RELAY_PAUSES}</td><td>counter</td><td></td>
 *       <td>Times the relay waited because Kafka or the database was unavailable</td></tr>
 *   <tr><td>{@value #MERGED}</td><td>counter</td><td>{@code source_type}, {@code outcome}</td>
 *       <td>Chunk items: {@code created}, {@code updated}, {@code unchanged}, {@code stale}, {@code rejected}</td></tr>
 * </table>
 *
 * <p>The gauges are set by {@link CatalogOutboxMonitor}, not read from the database at each scrape. They are
 * {@code NaN} until the first sample and while the database cannot be read. Every instance reports the same table.
 * The counters count committed work only.
 */
@Component
public class CatalogMetrics {

    public static final String BACKLOG = "catalog.outbox.backlog";
    public static final String OLDEST_AGE = "catalog.outbox.oldest.age";
    public static final String POISON = "catalog.outbox.poison";
    public static final String PUBLISHED = "catalog.outbox.published";
    public static final String PUBLISH_DELAY = "catalog.outbox.publish.delay";
    public static final String PUBLISH_FAILURES = "catalog.outbox.publish.failures";
    public static final String RELAY_PAUSES = "catalog.outbox.relay.pauses";
    public static final String MERGED = "catalog.merge.entries";

    private final MeterRegistry registry;
    private final Counter relayPauses;

    // Read by the gauges. The gauges keep only a weak reference to this bean, which the context holds.
    private volatile double backlog = Double.NaN;
    private volatile double oldestAgeSeconds = Double.NaN;
    private volatile double poison = Double.NaN;

    public CatalogMetrics(MeterRegistry registry) {
        this.registry = registry;
        Gauge.builder(BACKLOG, this, metrics -> metrics.backlog)
                .description("Outbox rows waiting to be published").baseUnit("rows").register(registry);
        TimeGauge.builder(OLDEST_AGE, this, TimeUnit.SECONDS, metrics -> metrics.oldestAgeSeconds)
                .description("Age of the oldest outbox row waiting to be published").register(registry);
        Gauge.builder(POISON, this, metrics -> metrics.poison)
                .description("Outbox rows the relay gave up on").baseUnit("rows").register(registry);
        relayPauses = Counter.builder(RELAY_PAUSES)
                .description("Times the relay waited because Kafka or the database was unavailable")
                .register(registry);
    }

    /**
     * @param oldestOccurredAt when the oldest waiting row was written, or {@code null} without a backlog
     */
    public void recordBacklog(long waiting, Instant oldestOccurredAt, long poisonRows, Instant now) {
        backlog = waiting;
        oldestAgeSeconds = oldestOccurredAt == null ? 0
                : Math.max(0, Duration.between(oldestOccurredAt, now).toMillis() / 1000.0);
        poison = poisonRows;
    }

    /** The database could not be read: the gauges show no value rather than an old one. */
    public void recordBacklogUnknown() {
        backlog = Double.NaN;
        oldestAgeSeconds = Double.NaN;
        poison = Double.NaN;
    }

    public void recordPublished(CatalogOutbox event, Instant publishedAt) {
        Counter.builder(PUBLISHED).description("Outbox rows acknowledged by Kafka")
                .tag("topic", event.getTopic()).register(registry).increment();
        if (event.getOccurredAt() != null && !publishedAt.isBefore(event.getOccurredAt())) {
            Timer.builder(PUBLISH_DELAY).description("Time from the event to its acknowledgement by Kafka")
                    .tag("topic", event.getTopic()).publishPercentileHistogram()
                    .maximumExpectedValue(Duration.ofMinutes(10)).register(registry)
                    .record(Duration.between(event.getOccurredAt(), publishedAt));
        }
    }

    /**
     * @param poisoned whether the relay gave up on the row
     */
    public void recordPublishFailure(CatalogOutbox event, boolean poisoned) {
        Counter.builder(PUBLISH_FAILURES).description("Outbox rows refused because of their content")
                .tag("topic", event.getTopic()).tag("outcome", poisoned ? "poison" : "retry")
                .register(registry).increment();
    }

    /**
     * Runs the recording when the current transaction commits, and not at all if it is rolled back. Without a
     * transaction, it runs at once.
     */
    public static void afterCommit(Runnable recording) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            recording.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                recording.run();
            }
        });
    }

    public void recordRelayPause() {
        relayPauses.increment();
    }

    public void recordMerge(String sourceType, int created, int updated, int unchanged, int stale, int rejected) {
        merged(sourceType, "created", created);
        merged(sourceType, "updated", updated);
        merged(sourceType, "unchanged", unchanged);
        merged(sourceType, "stale", stale);
        merged(sourceType, "rejected", rejected);
    }

    private void merged(String sourceType, String outcome, int count) {
        // Registered also for 0, so that a rate query finds the series before the first item of this kind.
        Counter.builder(MERGED).description("Chunk items by merge outcome")
                .tag("source_type", sourceType).tag("outcome", outcome).register(registry).increment(count);
    }
}
