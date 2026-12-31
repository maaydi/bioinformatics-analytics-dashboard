package com.bioinformatics.geneservice.catalog.service;

import com.bioinformatics.geneservice.catalog.entity.CatalogOutbox;
import com.bioinformatics.geneservice.catalog.repository.CatalogOutboxRepository;
import com.bioinformatics.geneservice.catalog.service.CatalogEventPublisher.Delivery;
import com.bioinformatics.geneservice.config.CatalogOutboxProperties;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.apache.kafka.common.errors.RecordTooLargeException;
import org.apache.kafka.common.errors.TimeoutException;
import org.apache.kafka.common.errors.TopicAuthorizationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Tests when the relay goes on, waits, or gives up. The queries and Kafka are covered by
 * {@link CatalogOutboxRelayIntegrationTest}.
 */
class CatalogOutboxRelayTest {

    private static final int BATCH_SIZE = 2;
    private static final int MAX_ATTEMPTS = 3;
    private static final Duration INITIAL_BACKOFF = Duration.ofMillis(300);

    private final CatalogOutboxRepository outbox = mock();
    private final CatalogEventPublisher publisher = mock();
    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private CatalogOutboxRelay relay;

    @BeforeEach
    void setUp() {
        var settings = new CatalogOutboxProperties.Relay(true, BATCH_SIZE, Duration.ofMillis(10),
                Duration.ofSeconds(1), MAX_ATTEMPTS, INITIAL_BACKOFF, Duration.ofMinutes(1));
        relay = new CatalogOutboxRelay(outbox, publisher,
                new TransactionTemplate(mock(PlatformTransactionManager.class)),
                new CatalogOutboxProperties(settings, Duration.ofDays(7), Duration.ofHours(1), Duration.ofSeconds(15)),
                new CatalogMetrics(meters));
    }

    @Test
    void continuesUntilABatchIsNotFull() {
        nextBatches(List.of(row(1, 0), row(2, 0)), List.of(row(3, 0), row(4, 0)), List.of(row(5, 0)));
        when(publisher.publish(any())).thenAnswer(call -> call.<List<CatalogOutbox>>getArgument(0).stream()
                .map(event -> new Delivery(event, null)).toList());

        relay.relayPending();

        verify(outbox).markPublished(eq(List.of(1L, 2L)), any());
        verify(outbox).markPublished(eq(List.of(3L, 4L)), any());
        verify(outbox).markPublished(eq(List.of(5L)), any());
        verify(outbox, times(3)).lockNextBatch(any(), eq(BATCH_SIZE));
        assertThat(meters.get(CatalogMetrics.PUBLISHED).tag("topic", "catalog.test").counter().count()).isEqualTo(5);
        var delay = meters.get(CatalogMetrics.PUBLISH_DELAY).tag("topic", "catalog.test").timer();
        assertThat(delay.count()).isEqualTo(5);
        assertThat(delay.max(TimeUnit.SECONDS)).isBetween(2.0, 3.0);
    }

    @Test
    void anEmptyOutboxDoesNotUseKafka() {
        nextBatches(List.of());

        relay.relayPending();

        verify(publisher, never()).publish(any());
    }

    @Test
    void aBadRowIsRetriedLaterAndTheOthersArePublished() {
        var bad = row(1, 1);
        var good = row(2, 0);
        nextBatches(List.of(bad, good), List.of());
        when(publisher.publish(any())).thenReturn(List.of(
                new Delivery(bad, new RecordTooLargeException("too large")), new Delivery(good, null)));
        var before = Instant.now();

        relay.relayPending();

        var retryAt = ArgumentCaptor.forClass(Instant.class);
        verify(outbox).scheduleRetry(eq(1L), eq(2), contains("too large"), retryAt.capture());
        // Second failure: twice the initial wait
        assertThat(retryAt.getValue()).isCloseTo(before.plus(INITIAL_BACKOFF.multipliedBy(2)),
                within(Duration.ofMillis(250)));
        verify(outbox).markPublished(eq(List.of(2L)), any());
        // The relay itself did not stop
        verify(outbox, times(2)).lockNextBatch(any(), anyInt());
        assertThat(failures("retry")).isEqualTo(1);
        assertThat(failures("poison")).isZero();
        assertThat(meters.get(CatalogMetrics.RELAY_PAUSES).counter().count()).isZero();
    }

    @Test
    void aBadRowIsFlaggedAfterTheLastAttempt() {
        var bad = row(1, MAX_ATTEMPTS - 1);
        nextBatches(List.of(bad));
        when(publisher.publish(any()))
                .thenReturn(List.of(new Delivery(bad, new RecordTooLargeException("too large"))));

        relay.relayPending();

        verify(outbox).markFailed(eq(1L), eq(MAX_ATTEMPTS), contains("too large"), any());
        verify(outbox, never()).scheduleRetry(anyLong(), anyInt(), anyString(), any());
        assertThat(failures("poison")).isEqualTo(1);
        assertThat(failures("retry")).isZero();
    }

    static Stream<Exception> brokerFailures() {
        return Stream.of(new TimeoutException("no broker"), new TopicAuthorizationException("no access"));
    }

    @ParameterizedTest
    @MethodSource("brokerFailures")
    void aBrokerFailureStopsTheRelayForAWhileWithoutCountingAnAttempt(Exception failure) throws Exception {
        var acknowledged = row(1, 0);
        var refused = row(2, 0);
        nextBatches(List.of(acknowledged, refused), List.of());
        when(publisher.publish(any()))
                .thenReturn(List.of(new Delivery(acknowledged, null), new Delivery(refused, failure)));

        relay.relayPending();
        relay.relayPending();

        verify(outbox).markPublished(eq(List.of(1L)), any());
        verify(outbox, never()).scheduleRetry(anyLong(), anyInt(), anyString(), any());
        verify(outbox, never()).markFailed(anyLong(), anyInt(), anyString(), any());
        verify(outbox, times(1)).lockNextBatch(any(), anyInt());

        Thread.sleep(INITIAL_BACKOFF.plusMillis(50));
        relay.relayPending();
        verify(outbox, times(2)).lockNextBatch(any(), anyInt());
        assertThat(meters.get(CatalogMetrics.RELAY_PAUSES).counter().count()).isEqualTo(1);
        assertThat(failures("retry") + failures("poison")).as("not the fault of the row").isZero();
    }

    @Test
    void aDatabaseFailureStopsTheRelayForAWhile() {
        when(outbox.lockNextBatch(any(), anyInt())).thenThrow(new DataAccessResourceFailureException("no database"));

        relay.relayPending();
        relay.relayPending();

        verify(outbox, times(1)).lockNextBatch(any(), anyInt());
        assertThat(meters.get(CatalogMetrics.RELAY_PAUSES).counter().count()).isEqualTo(1);
    }

    @SafeVarargs
    private void nextBatches(List<CatalogOutbox> first, List<CatalogOutbox>... others) {
        when(outbox.lockNextBatch(any(), anyInt())).thenReturn(first, others);
    }

    private double failures(String outcome) {
        return meters.find(CatalogMetrics.PUBLISH_FAILURES).tag("outcome", outcome).counters().stream()
                .mapToDouble(counter -> counter.count()).sum();
    }

    /** Written 2.5 s before the test publishes it. */
    private static CatalogOutbox row(long id, int attempts) {
        return CatalogOutbox.builder().id(id).aggregateType("PROTEIN_ENTRY").aggregateId("P" + id)
                .topic("catalog.test").occurredAt(Instant.now().minusMillis(2500)).attempts(attempts).build();
    }
}
