package com.bioinformatics.analyticsservice.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

@Configuration
public class ViewRefreshKafkaConfig {

    /**
     * Delivers a failed refresh again until it succeeds.
     *
     * <p>The default handler gives up after 10 immediate attempts and skips the event. Waiting events lose nothing
     * by staying behind a failing one, because every event refreshes the same views. Events that cannot be read
     * are still skipped.
     */
    @Bean
    public DefaultErrorHandler viewRefreshErrorHandler(ApplicationProperties properties) {
        return new DefaultErrorHandler(new FixedBackOff(
                properties.viewRefresh().redeliveryIntervalMs(), FixedBackOff.UNLIMITED_ATTEMPTS));
    }
}
