package com.bioinformatics.exportservice.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

@ConfigurationProperties(prefix = "app")
public record ApplicationProperties(@DefaultValue Export export) {
    public record Export(@DefaultValue("100000") int maxRows, @DefaultValue String tempDir,
                         @DefaultValue ThreadPoolSettings pool, @DefaultValue Batch batch,
                         @DefaultValue Cleanup cleanup,
                         @DefaultValue("com.bioinformatics") String basePackage) {
    }

    public record ThreadPoolSettings(int coreSize,
                                     int maxSize,
                                     int queueCapacity,
                                     String threadNamePrefix) {

    }

    public record Batch(@DefaultValue("500") int chunkSize) {
    }

    /**
     * Files and records of a deleted pipeline are removed after {@code retentionDays}. {@code interval} is how often to look.
     */
    public record Cleanup(@DefaultValue("30") long retentionDays,
                          @DefaultValue("1d") Duration interval) {
    }
}
