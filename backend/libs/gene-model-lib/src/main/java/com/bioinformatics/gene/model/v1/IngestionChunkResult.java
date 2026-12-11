package com.bioinformatics.gene.model.v1;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.Valid;
import jakarta.validation.constraints.PositiveOrZero;

import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record IngestionChunkResult(
        @PositiveOrZero long created,
        @PositiveOrZero long updated,
        @PositiveOrZero long unchanged,
        @PositiveOrZero long stale,
        @PositiveOrZero long rejected,
        @Valid List<RejectedItem> rejectedItems
) {
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record RejectedItem(int itemIndex, String accession, String reason) {
    }
}
