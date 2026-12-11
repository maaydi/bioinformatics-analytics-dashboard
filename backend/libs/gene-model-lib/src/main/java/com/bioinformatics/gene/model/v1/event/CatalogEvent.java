package com.bioinformatics.gene.model.v1.event;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.UUID;

@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = true)
public record CatalogEvent<T>(
        UUID eventId,
        String eventType,
        int schemaVersion,
        Instant occurredAt,
        Long aggregateVersion,
        String correlationId,
        CatalogActor actor,
        T payload
) {
}
