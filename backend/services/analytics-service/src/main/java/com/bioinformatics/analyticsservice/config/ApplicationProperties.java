package com.bioinformatics.analyticsservice.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties(prefix = "app")
public record ApplicationProperties(@DefaultValue ViewRefresh viewRefresh) {

    public record ViewRefresh(
            int maxAttempts,
            long perViewTimeoutMs,
            long retryBackoffMs,
            long sequenceSlaMs,
            // Wait before a failed refresh is delivered again. Keep it well below max.poll.interval.ms (5 minutes).
            @DefaultValue("60000") long redeliveryIntervalMs
    ) {

        public ViewRefresh {
            if (maxAttempts < 1) {
                throw new IllegalStateException(
                        "app.view-refresh.max-attempts must be >= 1"
                );
            }

            if (perViewTimeoutMs < 1) {
                throw new IllegalStateException(
                        "app.view-refresh.per-view-timeout-ms must be >= 1"
                );
            }

            if (retryBackoffMs < 0) {
                throw new IllegalStateException(
                        "app.view-refresh.retry-backoff-ms must be >= 0"
                );
            }

            if (sequenceSlaMs < 1) {
                throw new IllegalStateException(
                        "app.view-refresh.sequence-sla-ms must be >= 1"
                );
            }

            if (redeliveryIntervalMs < 1) {
                throw new IllegalStateException(
                        "app.view-refresh.redelivery-interval-ms must be >= 1"
                );
            }
        }
    }
}
