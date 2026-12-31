package com.bioinformatics.geneservice.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * Settings of the catalog outbox (ARCH-002 §3.6).
 *
 * @param relay           publication of the outbox rows to Kafka
 * @param retention       how long a published row is kept
 * @param cleanupInterval time between two cleanups of published rows
 * @param metricsInterval time between two measurements of the backlog for the metrics
 */
@Validated
@ConfigurationProperties(prefix = "catalog.outbox")
public record CatalogOutboxProperties(
        @DefaultValue @Valid Relay relay,
        @DefaultValue("7d") Duration retention,
        @DefaultValue("1h") Duration cleanupInterval,
        @DefaultValue("15s") Duration metricsInterval) {

    @AssertTrue(message = "retention and cleanup-interval must be positive")
    public boolean isCleanupValid() {
        return retention.isPositive() && cleanupInterval.isPositive();
    }

    @AssertTrue(message = "metrics-interval must be at least 1s")
    public boolean isMetricsIntervalValid() {
        return metricsInterval.compareTo(Duration.ofSeconds(1)) >= 0;
    }

    /**
     * @param enabled        whether this instance publishes outbox rows
     * @param batchSize      maximum number of rows locked and sent in one transaction
     * @param pollInterval   wait between two polls when there is no backlog
     * @param sendTimeout    how long Kafka has to accept a row; also limits how long the batch transaction stays open
     * @param maxAttempts    failed attempts after which a row is flagged and no longer sent
     * @param initialBackoff wait after the first failure; doubles with each further one
     * @param maxBackoff     upper limit of that wait
     */
    public record Relay(
            @DefaultValue("true") boolean enabled,
            @DefaultValue("500") @Min(1) @Max(10_000) int batchSize,
            @DefaultValue("200ms") Duration pollInterval,
            @DefaultValue("30s") Duration sendTimeout,
            @DefaultValue("10") @Min(1) int maxAttempts,
            @DefaultValue("1s") Duration initialBackoff,
            @DefaultValue("1m") Duration maxBackoff) {

        private static final int MAX_DOUBLINGS = 20;

        @AssertTrue(message = "poll-interval must be positive and send-timeout at least 1s")
        public boolean isTimingValid() {
            return pollInterval.isPositive() && sendTimeout.compareTo(Duration.ofSeconds(1)) >= 0;
        }

        @AssertTrue(message = "initial-backoff must be positive and not longer than max-backoff")
        public boolean isBackoffValid() {
            return initialBackoff.isPositive() && initialBackoff.compareTo(maxBackoff) <= 0;
        }

        /**
         * Wait after the given number of failures in a row, starting at 1.
         */
        public Duration backoffAfter(int failures) {
            var backoff = initialBackoff.multipliedBy(1L << Math.min(failures - 1, MAX_DOUBLINGS));
            return backoff.compareTo(maxBackoff) < 0 ? backoff : maxBackoff;
        }
    }
}
