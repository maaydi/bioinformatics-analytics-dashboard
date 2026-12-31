package com.bioinformatics.geneservice.config;

import com.bioinformatics.geneservice.catalog.service.CatalogOutboxCleanup;
import com.bioinformatics.geneservice.catalog.service.CatalogOutboxMonitor;
import com.bioinformatics.geneservice.catalog.service.CatalogOutboxRelay;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;

/**
 * Schedules the outbox relay, the cleanup of published rows and the measurement of the backlog.
 *
 * <p>The tasks are registered here and not with {@code @Scheduled}, so that the intervals have one validated source
 * and a poll every 200 ms does not create a trace each time.
 */
@Configuration
@EnableScheduling
@EnableConfigurationProperties(CatalogOutboxProperties.class)
@RequiredArgsConstructor
public class CatalogOutboxConfig implements SchedulingConfigurer {

    private final CatalogOutboxProperties properties;
    private final CatalogOutboxRelay relay;
    private final CatalogOutboxCleanup cleanup;
    private final CatalogOutboxMonitor monitor;

    @Override
    public void configureTasks(ScheduledTaskRegistrar registrar) {
        if (properties.relay().enabled()) {
            registrar.addFixedDelayTask(relay::relayPending, properties.relay().pollInterval());
        }
        registrar.addFixedDelayTask(cleanup::deleteExpired, properties.cleanupInterval());
        registrar.addFixedDelayTask(monitor::sample, properties.metricsInterval());
    }
}
