package com.bioinformatics.importservice.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;
import java.util.List;

@ConfigurationProperties(prefix = "app")
public record ApplicationProperties(ImportConfig importConfig, Batch batch) {

    public record ImportConfig(String tempDir,
                               List<String> extensions,
                               ThreadPoolSettings pool,
                               @DefaultValue Cleanup cleanup) {
    }

    /**
     * Uploads that were not imported are deleted after {@code retention}. {@code interval} is how often to look.
     */
    public record Cleanup(@DefaultValue("7d") Duration retention,
                          @DefaultValue("1d") Duration interval) {
    }

    public record ThreadPoolSettings(int coreSize,
                                     int maxSize,
                                     int queueCapacity,
                                     String threadNamePrefix) {

    }

    public record Batch(int chunkSize, int skipLimit) {
    }
}
