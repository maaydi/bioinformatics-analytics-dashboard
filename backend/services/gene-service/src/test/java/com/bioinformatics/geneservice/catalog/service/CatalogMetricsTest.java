package com.bioinformatics.geneservice.catalog.service;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;

/**
 * Tests the gauges of {@link CatalogMetrics} and how {@link CatalogOutboxMonitor} handles a database failure. The
 * query itself is covered by {@link CatalogOutboxRelayIntegrationTest}.
 */
class CatalogMetricsTest {

    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private final CatalogMetrics metrics = new CatalogMetrics(meters);

    @Test
    void gaugesHaveNoValueBeforeTheFirstSample() {
        assertThat(gauge(CatalogMetrics.BACKLOG)).isNaN();
        assertThat(gauge(CatalogMetrics.OLDEST_AGE)).isNaN();
        assertThat(gauge(CatalogMetrics.POISON)).isNaN();
    }

    @Test
    void ageIsMeasuredFromTheOldestWaitingRow() {
        var now = Instant.parse("2026-12-31T12:00:00Z");

        metrics.recordBacklog(42, now.minus(Duration.ofMillis(90_500)), 3, now);

        assertThat(gauge(CatalogMetrics.BACKLOG)).isEqualTo(42);
        assertThat(gauge(CatalogMetrics.OLDEST_AGE)).isEqualTo(90.5);
        assertThat(meters.get(CatalogMetrics.OLDEST_AGE).timeGauge().baseTimeUnit()).hasToString("SECONDS");
        assertThat(gauge(CatalogMetrics.POISON)).isEqualTo(3);

        metrics.recordBacklog(0, null, 3, now);
        assertThat(gauge(CatalogMetrics.OLDEST_AGE)).isZero();

        metrics.recordBacklog(1, now.plusSeconds(5), 0, now);
        assertThat(gauge(CatalogMetrics.OLDEST_AGE)).as("clock of another instance ahead").isZero();
    }

    @Test
    void monitorShowsNoValueWhileTheDatabaseCannotBeRead() {
        var jdbcTemplate = mock(JdbcTemplate.class);
        var monitor = new CatalogOutboxMonitor(jdbcTemplate, metrics);
        metrics.recordBacklog(5, Instant.now(), 1, Instant.now());

        doThrow(new DataAccessResourceFailureException("no database"))
                .when(jdbcTemplate).query(anyString(), any(RowCallbackHandler.class));
        monitor.sample();

        assertThat(gauge(CatalogMetrics.BACKLOG)).isNaN();
        assertThat(gauge(CatalogMetrics.OLDEST_AGE)).isNaN();
        assertThat(gauge(CatalogMetrics.POISON)).isNaN();

        doNothing().when(jdbcTemplate).query(anyString(), any(RowCallbackHandler.class));
        monitor.sample();
    }

    @Test
    void withoutATransactionTheRecordingRunsAtOnce() {
        var ran = new boolean[1];

        CatalogMetrics.afterCommit(() -> ran[0] = true);

        assertThat(ran[0]).isTrue();
    }

    private double gauge(String name) {
        return meters.get(name).gauge().value();
    }
}
