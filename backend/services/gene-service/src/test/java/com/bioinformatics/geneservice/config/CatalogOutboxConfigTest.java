package com.bioinformatics.geneservice.config;

import com.bioinformatics.geneservice.catalog.service.CatalogOutboxCleanup;
import com.bioinformatics.geneservice.catalog.service.CatalogOutboxMonitor;
import com.bioinformatics.geneservice.catalog.service.CatalogOutboxRelay;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.validation.autoconfigure.ValidationAutoConfiguration;
import org.springframework.scheduling.config.IntervalTask;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/**
 * Tests the {@code catalog.outbox} settings and what is scheduled from them.
 */
class CatalogOutboxConfigTest {

    private final ApplicationContextRunner contexts = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(ValidationAutoConfiguration.class))
            .withUserConfiguration(PropertiesOnly.class);

    private final CatalogOutboxRelay relay = mock();
    private final CatalogOutboxCleanup cleanup = mock();
    private final CatalogOutboxMonitor monitor = mock();

    @Test
    void defaultsMatchThePlan() {
        contexts.run(context -> assertThat(context.getBean(CatalogOutboxProperties.class)).isEqualTo(
                new CatalogOutboxProperties(
                        new CatalogOutboxProperties.Relay(true, 500, Duration.ofMillis(200), Duration.ofSeconds(30),
                                10, Duration.ofSeconds(1), Duration.ofMinutes(1)),
                        Duration.ofDays(7), Duration.ofHours(1), Duration.ofSeconds(15))));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "relay.batch-size=0", "relay.batch-size=10001", "relay.max-attempts=0", "relay.poll-interval=0s",
            "relay.send-timeout=500ms", "relay.initial-backoff=0s", "relay.initial-backoff=2m", "retention=0d",
            "cleanup-interval=0s", "metrics-interval=500ms"})
    void refusesInvalidSettings(String setting) {
        contexts.withPropertyValues("catalog.outbox." + setting)
                .run(context -> assertThat(context).hasFailed());
    }

    @ParameterizedTest
    @CsvSource({"1, 1", "2, 2", "6, 32", "7, 60", "100, 60"})
    void backoffDoublesUpToTheLimit(int failures, long seconds) {
        contexts.run(context -> assertThat(context.getBean(CatalogOutboxProperties.class).relay()
                .backoffAfter(failures)).isEqualTo(Duration.ofSeconds(seconds)));
    }

    @Test
    void schedulesTheRelayTheCleanupAndTheMonitor() {
        var tasks = schedule(true);

        assertThat(tasks).extracting(IntervalTask::getIntervalDuration)
                .containsExactly(Duration.ofMillis(200), Duration.ofHours(1), Duration.ofSeconds(15));
        tasks.forEach(task -> task.getRunnable().run());
        verify(relay).relayPending();
        verify(cleanup).deleteExpired();
        verify(monitor).sample();
    }

    @Test
    void aDisabledRelayIsNotScheduledButTheCleanupAndTheMonitorAre() {
        assertThat(schedule(false)).extracting(IntervalTask::getIntervalDuration)
                .containsExactly(Duration.ofHours(1), Duration.ofSeconds(15));
    }

    private List<IntervalTask> schedule(boolean relayEnabled) {
        var settings = new CatalogOutboxProperties.Relay(relayEnabled, 500, Duration.ofMillis(200),
                Duration.ofSeconds(30), 10, Duration.ofSeconds(1), Duration.ofMinutes(1));
        var registrar = new ScheduledTaskRegistrar();
        new CatalogOutboxConfig(new CatalogOutboxProperties(settings, Duration.ofDays(7), Duration.ofHours(1),
                Duration.ofSeconds(15)), relay, cleanup, monitor).configureTasks(registrar);
        return registrar.getFixedDelayTaskList();
    }

    @EnableConfigurationProperties(CatalogOutboxProperties.class)
    static class PropertiesOnly {
    }
}
