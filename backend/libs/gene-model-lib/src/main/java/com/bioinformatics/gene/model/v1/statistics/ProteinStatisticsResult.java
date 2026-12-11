package com.bioinformatics.gene.model.v1.statistics;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.bioinformatics.gene.model.v1.GeneSearchRequest;

import java.time.Instant;
import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record ProteinStatisticsResult(
        Instant generatedAt,
        GeneSearchRequest criteria,
        DashboardKpis kpis,
        List<LengthHistogramBucket> lengthHistogram,
        List<OrganismCount> organisms,
        List<ReviewedRatio> reviewedRatios,
        List<EvidenceDistribution> evidenceLevels,
        List<KeywordFrequency> keywordFrequencies,
        List<LengthWeightCount> lengthWeightCounts,
        AnalyticsSubset subset
) {
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record DashboardKpis(
            long totalProteins,
            long reviewedCount,
            long unreviewedCount,
            int organismCount,
            int taxonCount,
            int avgLength,
            long avgMolecularWeight,
            int minLength,
            int maxLength
    ) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record LengthHistogramBucket(int bucket, long rangeMin, long rangeMax, long count) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record OrganismCount(
            String organismName,
            int taxid,
            int total,
            int reviewedCount,
            int unreviewedCount,
            int avgLength
    ) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ReviewedRatio(boolean reviewed, long count) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record EvidenceDistribution(int evidenceLevel, String label, long count) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record KeywordFrequency(String keyword, long count) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record LengthWeightCount(int length, int moleculeWeight, long count) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record AnalyticsSubset(
            long count,
            long avgLength,
            long reviewedCount,
            long reviewedRatio,
            List<LengthHistogramBucket> lengthDistribution,
            List<EvidenceDistribution> evidenceDistribution
    ) {
    }
}
