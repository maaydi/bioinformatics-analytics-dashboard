package com.bioinformatics.geneservice.catalog.service;

import com.bioinformatics.gene.model.v1.statistics.ProteinStatisticsRequest;
import com.bioinformatics.gene.model.v1.statistics.ProteinStatisticsResult;
import com.bioinformatics.gene.model.v1.statistics.ProteinStatisticsResult.AnalyticsSubset;
import com.bioinformatics.gene.model.v1.statistics.ProteinStatisticsResult.DashboardKpis;
import com.bioinformatics.gene.model.v1.statistics.ProteinStatisticsResult.EvidenceDistribution;
import com.bioinformatics.gene.model.v1.statistics.ProteinStatisticsResult.LengthHistogramBucket;
import com.bioinformatics.gene.model.v1.statistics.ProteinStatisticsResult.ReviewedRatio;
import com.bioinformatics.geneservice.catalog.repository.ProteinStatisticsRepository;
import com.bioinformatics.geneservice.catalog.specification.GeneSpecification;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Computes the aggregates of the statistics API (ARCH-002 §3.3, task 4.10) on the local catalog.
 *
 * <p>All queries run in one {@code REPEATABLE READ} transaction, so they read one snapshot: a chunk committed during
 * the call is in none of the results or in all of them. {@code generatedAt} is the start of that transaction.
 *
 * <p>The transaction is not marked read-only in Spring, because a read-only transaction goes to the replica
 * ({@code RoutingDataSourceConfig}). A replica can lag behind, and analytics calls this endpoint right after an
 * ingestion completed: it must see every chunk. PostgreSQL still refuses writes, through {@code SET TRANSACTION READ
 * ONLY}. The criteria never reach UniProt.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class ProteinStatisticsService {

    private final ProteinStatisticsRepository repository;
    private final JdbcTemplate jdbcTemplate;

    @Transactional(isolation = Isolation.REPEATABLE_READ)
    public ProteinStatisticsResult compute(ProteinStatisticsRequest request) {
        // Must come first: SET TRANSACTION is refused after a query, and the snapshot is taken at the first query.
        jdbcTemplate.execute("SET TRANSACTION READ ONLY");
        var generatedAt = jdbcTemplate.queryForObject("SELECT now()", OffsetDateTime.class);

        var spec = GeneSpecification.fromRequest(request.criteria());
        var kpis = repository.kpis(spec);
        var histogram = repository.lengthHistogram(spec);
        var evidence = repository.evidenceLevels(spec);
        var result = new ProteinStatisticsResult(
                generatedAt == null ? null : generatedAt.toInstant(),
                request.criteria(),
                kpis,
                histogram,
                repository.organisms(spec, request.organismLimit()),
                reviewedRatios(kpis),
                evidence,
                repository.keywordFrequencies(spec, request.keywordLimit()),
                repository.lengthWeightCounts(spec),
                subset(kpis, histogram, evidence));
        log.debug("[CATALOG] Statistics computed - totalProteins={}, generatedAt={}", kpis.totalProteins(),
                result.generatedAt());
        return result;
    }

    /** As {@code analytics.mv_reviewed_ratio}: one row per value that occurs, unreviewed first. */
    static List<ReviewedRatio> reviewedRatios(DashboardKpis kpis) {
        var ratios = new ArrayList<ReviewedRatio>(2);
        if (kpis.unreviewedCount() > 0) {
            ratios.add(new ReviewedRatio(false, kpis.unreviewedCount()));
        }
        if (kpis.reviewedCount() > 0) {
            ratios.add(new ReviewedRatio(true, kpis.reviewedCount()));
        }
        return List.copyOf(ratios);
    }

    /** The compare block, as the legacy {@code getAnalyticsSubset}: the ratio is a percentage rounded down. */
    static AnalyticsSubset subset(DashboardKpis kpis, List<LengthHistogramBucket> histogram,
                                  List<EvidenceDistribution> evidence) {
        var count = kpis.totalProteins();
        if (count == 0) {
            return new AnalyticsSubset(0, 0, 0, 0, List.of(), List.of());
        }
        return new AnalyticsSubset(count, kpis.avgLength(), kpis.reviewedCount(), kpis.reviewedCount() * 100 / count,
                histogram, evidence);
    }
}
