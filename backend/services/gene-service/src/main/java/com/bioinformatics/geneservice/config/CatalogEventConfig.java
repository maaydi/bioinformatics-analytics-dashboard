package com.bioinformatics.geneservice.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

@Configuration
public class CatalogEventConfig {

    private static final long RETRY_INTERVAL_MS = 60_000;

    /**
     * Retries until the caches are cleared. The default handler skips the event after 10 immediate attempts,
     * so a short Redis outage would leave old results in the cache.
     */
    @Bean
    public DefaultErrorHandler catalogEventErrorHandler() {
        return new DefaultErrorHandler(new FixedBackOff(RETRY_INTERVAL_MS, FixedBackOff.UNLIMITED_ATTEMPTS));
    }
}
