package com.bioinformatics.gene.model.v1.event;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.time.Instant;

@JsonIgnoreProperties(ignoreUnknown = true)
public record ProteinIngestionCompletedPayload(
        String ingestionId,
        String sourceType,
        long created,
        long updated,
        long unchanged,
        long stale,
        long rejected,
        Instant completedAt
) {
}
