package com.bioinformatics.geneservice.catalog.service;

import com.bioinformatics.gene.model.v1.GeneSearchRequest;
import com.bioinformatics.gene.model.v1.ProteinEntryUpsert;
import com.bioinformatics.gene.model.v1.event.CatalogActor;
import com.bioinformatics.gene.model.v1.statistics.ProteinStatisticsRequest;
import com.bioinformatics.gene.model.v1.statistics.ProteinStatisticsResult.AnalyticsSubset;
import com.bioinformatics.gene.model.v1.statistics.ProteinStatisticsResult.DashboardKpis;
import com.bioinformatics.gene.model.v1.statistics.ProteinStatisticsResult.EvidenceDistribution;
import com.bioinformatics.gene.model.v1.statistics.ProteinStatisticsResult.KeywordFrequency;
import com.bioinformatics.gene.model.v1.statistics.ProteinStatisticsResult.LengthHistogramBucket;
import com.bioinformatics.gene.model.v1.statistics.ProteinStatisticsResult.LengthWeightCount;
import com.bioinformatics.gene.model.v1.statistics.ProteinStatisticsResult.OrganismCount;
import com.bioinformatics.gene.model.v1.statistics.ProteinStatisticsResult.ReviewedRatio;
import com.bioinformatics.geneservice.catalog.repository.ProteinStatisticsRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cache.CacheManager;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.reset;

/**
 * Integration tests of the statistics API (ARCH-002 task 4.10) on a real PostgreSQL: aggregate values, filters,
 * equality with the legacy analytics views, and one snapshot for all results.
 */
@Testcontainers
@SpringBootTest
class ProteinStatisticsServiceIntegrationTest {

    private static final CatalogActor ACTOR = new CatalogActor("analytics-service", "SERVICE", "analytics-service");

    @MockitoBean
    private CacheManager cacheManager;

    @MockitoSpyBean
    private ProteinStatisticsRepository repository;

    @Autowired
    private ProteinStatisticsService statistics;

    @Autowired
    private ProteinIngestionService ingestionService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void filteredCriteriaGiveEveryAggregateOfTheMatchingProteins() {
        seed("ing-stat-1",
                protein("P40001", "Statistics organism A", 900001).reviewed(true).length(100).molecularWeight(11000)
                        .evidenceLevel((short) 1).keywords(List.of("StatKw alpha", "StatKw beta")).build(),
                protein("P40002", "Statistics organism A", 900001).length(101).molecularWeight(11100)
                        .evidenceLevel((short) 3).keywords(List.of("StatKw alpha")).build(),
                protein("P40003", "Statistics organism A", 900001).length(250).evidenceLevel((short) 3).build(),
                protein("P40004", "Statistics organism B", 900002).reviewed(true).length(100).molecularWeight(11000)
                        .evidenceLevel((short) 1).keywords(List.of("StatKw alpha")).build());
        var criteria = GeneSearchRequest.builder().organism("statistics organism").build();

        var before = Instant.now();
        var result = statistics.compute(new ProteinStatisticsRequest(criteria, 50, 100));

        assertThat(result.generatedAt()).isBetween(before.minusSeconds(5), Instant.now());
        assertThat(result.criteria()).isEqualTo(criteria);
        var kpis = new DashboardKpis(4, 2, 2, 2, 2, 138, 11033, 100, 250);
        assertThat(result.kpis()).isEqualTo(kpis);
        var histogram = List.of(new LengthHistogramBucket(2, 100, 199, 3), new LengthHistogramBucket(3, 200, 299, 1));
        assertThat(result.lengthHistogram()).isEqualTo(histogram);
        assertThat(result.organisms()).containsExactly(
                new OrganismCount("Statistics organism A", 900001, 3, 1, 2, 150),
                new OrganismCount("Statistics organism B", 900002, 1, 1, 0, 100));
        assertThat(result.reviewedRatios()).containsExactly(new ReviewedRatio(false, 2), new ReviewedRatio(true, 2));
        var evidence = List.of(new EvidenceDistribution(1, "Protein level", 2), new EvidenceDistribution(3, "Homology", 2));
        assertThat(result.evidenceLevels()).isEqualTo(evidence);
        assertThat(result.keywordFrequencies()).containsExactly(
                new KeywordFrequency("StatKw alpha", 3), new KeywordFrequency("StatKw beta", 1));
        assertThat(result.lengthWeightCounts()).as("P40003 has no molecular weight").containsExactly(
                new LengthWeightCount(100, 11000, 2), new LengthWeightCount(101, 11100, 1));
        assertThat(result.subset()).isEqualTo(new AnalyticsSubset(4, 138, 2, 50, histogram, evidence));

        var limited = statistics.compute(new ProteinStatisticsRequest(criteria, 1, 1));
        assertThat(limited.organisms()).extracting(OrganismCount::organismName).containsExactly("Statistics organism A");
        assertThat(limited.keywordFrequencies()).extracting(KeywordFrequency::keyword).containsExactly("StatKw alpha");
    }

    @Test
    void proteinWithSeveralMatchingKeywordsCountsOnce() {
        seed("ing-stat-2",
                protein("P40011", "Statistics keyword organism", 900011).length(300)
                        .keywords(List.of("StatKw2 one", "StatKw2 two")).build(),
                protein("P40012", "Statistics keyword organism", 900011).length(500)
                        .keywords(List.of("StatKw2 one")).build());

        var result = statistics.compute(ProteinStatisticsRequest.dashboard(
                GeneSearchRequest.builder().keywords(List.of("statkw2")).build()));

        assertThat(result.kpis().totalProteins()).isEqualTo(2);
        assertThat(result.kpis().avgLength()).isEqualTo(400);
        assertThat(result.organisms()).extracting(OrganismCount::total).containsExactly(2);
        assertThat(result.keywordFrequencies()).containsExactly(
                new KeywordFrequency("StatKw2 one", 2), new KeywordFrequency("StatKw2 two", 1));
    }

    @Test
    void averagesRoundHalfAwayFromZeroAsTheLegacyViews() {
        seed("ing-stat-3",
                protein("P40021", "Statistics rounding organism", 900021).length(100).molecularWeight(1).build(),
                protein("P40022", "Statistics rounding organism", 900021).length(101).molecularWeight(2).build());

        var result = statistics.compute(ProteinStatisticsRequest.dashboard(
                GeneSearchRequest.builder().taxid(900021).build()));

        assertThat(result.kpis().avgLength()).isEqualTo(101);
        assertThat(result.kpis().avgMolecularWeight()).isEqualTo(2);
        assertThat(result.organisms()).extracting(OrganismCount::avgLength).containsExactly(101);
        assertThat(result.subset().avgLength()).isEqualTo(101);
    }

    @Test
    void noMatchingProteinGivesZerosAndEmptyLists() {
        var result = statistics.compute(ProteinStatisticsRequest.dashboard(
                GeneSearchRequest.builder().organism("No statistics organism matches this").build()));

        assertThat(result.generatedAt()).isNotNull();
        assertThat(result.kpis()).isEqualTo(new DashboardKpis(0, 0, 0, 0, 0, 0, 0, 0, 0));
        assertThat(result.lengthHistogram()).isEmpty();
        assertThat(result.organisms()).isEmpty();
        assertThat(result.reviewedRatios()).isEmpty();
        assertThat(result.evidenceLevels()).isEmpty();
        assertThat(result.keywordFrequencies()).isEmpty();
        assertThat(result.lengthWeightCounts()).isEmpty();
        assertThat(result.subset()).isEqualTo(new AnalyticsSubset(0, 0, 0, 0, List.of(), List.of()));
    }

    /** The SQL below is the definition of the legacy views in analytics-service V1 (P6 parity). */
    @Test
    void emptyCriteriaGiveTheLegacyDashboardViews() {
        seed("ing-stat-4",
                protein("P40031", "Statistics view organism", 900031).reviewed(true).length(80).molecularWeight(9000)
                        .keywords(List.of("StatKw view")).build(),
                protein("P40032", "Statistics view organism", 900031).length(12000).evidenceLevel((short) 5).build());

        var result = statistics.compute(new ProteinStatisticsRequest(GeneSearchRequest.builder().build(), 200, 500));

        var kpis = jdbcTemplate.queryForMap("""
                SELECT COUNT(*) AS total_proteins, COUNT(*) FILTER (WHERE reviewed = TRUE) AS reviewed_count,
                       COUNT(DISTINCT organism_name) AS organism_count, COUNT(DISTINCT taxid) AS taxon_count,
                       ROUND(AVG(length)) AS avg_length, ROUND(AVG(molecular_weight)) AS avg_molecular_weight,
                       MIN(length) AS min_length, MAX(length) AS max_length
                FROM protein_entry""");
        var total = ((Number) kpis.get("total_proteins")).longValue();
        var reviewed = ((Number) kpis.get("reviewed_count")).longValue();
        assertThat(result.kpis()).isEqualTo(new DashboardKpis(total, reviewed, total - reviewed,
                ((Number) kpis.get("organism_count")).intValue(), ((Number) kpis.get("taxon_count")).intValue(),
                ((Number) kpis.get("avg_length")).intValue(), ((Number) kpis.get("avg_molecular_weight")).longValue(),
                ((Number) kpis.get("min_length")).intValue(), ((Number) kpis.get("max_length")).intValue()));

        assertThat(result.lengthHistogram()).isEqualTo(jdbcTemplate.query("""
                SELECT width_bucket(length, 0, 10000, 100) AS bucket,
                       (width_bucket(length, 0, 10000, 100) - 1) * 100 AS range_min,
                       width_bucket(length, 0, 10000, 100) * 100 - 1 AS range_max, COUNT(*) AS count
                FROM protein_entry GROUP BY bucket ORDER BY bucket""",
                (rs, i) -> new LengthHistogramBucket(rs.getInt(1), rs.getLong(2), rs.getLong(3), rs.getLong(4))));
        assertThat(result.lengthHistogram()).last().isEqualTo(new LengthHistogramBucket(101, 10000, 10099,
                jdbcTemplate.queryForObject("SELECT COUNT(*) FROM protein_entry WHERE length >= 10000", Long.class)));

        assertThat(result.organisms()).isEqualTo(jdbcTemplate.query("""
                SELECT organism_name, taxid, COUNT(*) AS total, COUNT(*) FILTER (WHERE reviewed = TRUE),
                       COUNT(*) FILTER (WHERE reviewed = FALSE), ROUND(AVG(length))
                FROM protein_entry GROUP BY organism_name, taxid
                ORDER BY total DESC, organism_name, taxid LIMIT 200""",
                (rs, i) -> new OrganismCount(rs.getString(1), rs.getInt(2), rs.getInt(3), rs.getInt(4), rs.getInt(5),
                        rs.getInt(6))));

        assertThat(result.reviewedRatios()).isEqualTo(jdbcTemplate.query(
                "SELECT reviewed, COUNT(*) FROM protein_entry GROUP BY reviewed ORDER BY reviewed",
                (rs, i) -> new ReviewedRatio(rs.getBoolean(1), rs.getLong(2))));

        assertThat(result.evidenceLevels()).isEqualTo(jdbcTemplate.query("""
                SELECT evidence_level, CASE evidence_level WHEN 1 THEN 'Protein level' WHEN 2 THEN 'Transcript level'
                       WHEN 3 THEN 'Homology' WHEN 4 THEN 'Predicted' WHEN 5 THEN 'Uncertain' END, COUNT(*)
                FROM protein_entry GROUP BY evidence_level ORDER BY evidence_level""",
                (rs, i) -> new EvidenceDistribution(rs.getInt(1), rs.getString(2), rs.getLong(3))));

        assertThat(result.keywordFrequencies()).isEqualTo(jdbcTemplate.query("""
                SELECT k.name AS keyword, COUNT(pk.protein_id) AS count
                FROM keyword k JOIN protein_keyword pk ON pk.keyword_id = k.id
                GROUP BY k.name ORDER BY count DESC, keyword LIMIT 500""",
                (rs, i) -> new KeywordFrequency(rs.getString(1), rs.getLong(2))));

        assertThat(result.lengthWeightCounts()).isEqualTo(jdbcTemplate.query("""
                SELECT length, molecular_weight, COUNT(*) FROM protein_entry WHERE molecular_weight IS NOT NULL
                GROUP BY length, molecular_weight ORDER BY length, molecular_weight""",
                (rs, i) -> new LengthWeightCount(rs.getInt(1), rs.getInt(2), rs.getLong(3))));
    }

    @Test
    void chunkCommittedDuringTheCallIsInNoResult() {
        seed("ing-stat-5", protein("P40041", "Statistics snapshot organism", 900041).length(100).build());
        var criteria = GeneSearchRequest.builder().taxid(900041).build();
        try {
            doAnswer(call -> {
                var kpis = call.callRealMethod();
                CompletableFuture.runAsync(() -> seed("ing-stat-6",
                        protein("P40042", "Statistics snapshot organism", 900041).length(5000).build())).join();
                return kpis;
            }).when(repository).kpis(any());

            var result = statistics.compute(ProteinStatisticsRequest.dashboard(criteria));

            assertThat(result.kpis().totalProteins()).isEqualTo(1);
            assertThat(result.lengthHistogram()).containsExactly(new LengthHistogramBucket(2, 100, 199, 1));
            assertThat(result.organisms()).extracting(OrganismCount::total).containsExactly(1);
            assertThat(result.evidenceLevels()).extracting(EvidenceDistribution::count).containsExactly(1L);
            assertThat(result.lengthWeightCounts()).isEmpty();
        } finally {
            reset(repository);
        }

        var after = statistics.compute(ProteinStatisticsRequest.dashboard(criteria));
        assertThat(after.kpis().totalProteins()).isEqualTo(2);
        assertThat(after.lengthHistogram()).extracting(LengthHistogramBucket::bucket).containsExactly(2, 51);
    }

    private void seed(String ingestionId, ProteinEntryUpsert... entries) {
        var result = ingestionService.upsertChunk(ingestionId, "FILE_DAT", ACTOR, List.of(entries));
        assertThat(result.rejectedItems()).isEmpty();
    }

    private static ProteinEntryUpsert.ProteinEntryUpsertBuilder protein(String accession, String organism, int taxid) {
        return ProteinEntryUpsert.builder()
                .accession(accession)
                .entryName(accession + "_STAT")
                .organismName(organism)
                .taxid(taxid)
                .length(100)
                .evidenceLevel((short) 1);
    }
}
