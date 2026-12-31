package com.bioinformatics.geneservice.config;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Min;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.unit.DataSize;
import org.springframework.validation.annotation.Validated;

/**
 * Limits of the internal API (ARCH-002 §3.6).
 *
 * @param maxChunkSize   maximum number of entries in one ingestion chunk
 * @param maxRequestSize maximum size of a request body under {@code /internal/**}
 */
@Validated
@ConfigurationProperties(prefix = "catalog.internal-api")
public record InternalApiProperties(
        @DefaultValue("1000") @Min(1) int maxChunkSize,
        @DefaultValue("50MB") DataSize maxRequestSize) {

    @AssertTrue(message = "max-request-size must be positive")
    public boolean isMaxRequestSizePositive() {
        return maxRequestSize.toBytes() > 0;
    }
}
