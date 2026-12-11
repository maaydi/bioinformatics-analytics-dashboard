package com.bioinformatics.gene.model.v1.statistics;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.bioinformatics.gene.model.v1.GeneSearchRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

@JsonIgnoreProperties(ignoreUnknown = true)
public record ProteinStatisticsRequest(
        @NotNull @Valid GeneSearchRequest criteria,
        @Min(1) @Max(200) int organismLimit,
        @Min(1) @Max(500) int keywordLimit
) {
    public static ProteinStatisticsRequest dashboard(GeneSearchRequest criteria) {
        return new ProteinStatisticsRequest(criteria, 50, 100);
    }
}
