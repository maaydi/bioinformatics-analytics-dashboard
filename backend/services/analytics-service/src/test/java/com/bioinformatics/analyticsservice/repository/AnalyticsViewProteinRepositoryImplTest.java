package com.bioinformatics.analyticsservice.repository;

import com.bioinformatics.analyticsservice.models.EvidenceDistributionDto;
import com.bioinformatics.analyticsservice.models.KeywordFrequencyDto;
import com.bioinformatics.analyticsservice.providers.postgres.repository.AnalyticsProteinRepository;
import com.bioinformatics.common.config.LegacyCatalogAutoConfiguration;
import com.bioinformatics.common.gene.entity.GoTerm;
import com.bioinformatics.common.gene.entity.Keyword;
import com.bioinformatics.common.gene.entity.ProteinEntry;
import com.bioinformatics.common.gene.entity.ProteinFeature;
import com.bioinformatics.common.gene.specification.GeneSpecification;
import com.bioinformatics.gene.model.v1.GeneSearchRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;


@DataJpaTest
@ImportAutoConfiguration(LegacyCatalogAutoConfiguration.class)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Testcontainers
class AnalyticsViewProteinRepositoryImplTest {

    @Autowired
    private TestEntityManager entityManager;

    @Autowired
    @Qualifier("analyticsProteinRepository")
    private AnalyticsProteinRepository repository;

    @BeforeEach
    void setUp() {
        entityManager.getEntityManager().createQuery("DELETE FROM ProteinEntry").executeUpdate();
    }

    @Test
    void getDashboardKpis_shouldCalculateAggregationsCorrectly() {
        var reviewedProtein = createTestProtein("P12345", "PROT_A", true, 300, 30000, (short) 1);
        var unreviewedProtein = createTestProtein("P67890", "PROT_B", false, 500, 50000, (short) 4);

        entityManager.persist(reviewedProtein);
        entityManager.persist(unreviewedProtein);
        entityManager.flush();

        var kpis = repository.getDashboardKpis(null);

        assertThat(kpis).isNotNull();
        assertThat(kpis.totalProteins()).isEqualTo(2L);
        assertThat(kpis.reviewedCount()).isEqualTo(1L);
        assertThat(kpis.unreviewedCount()).isEqualTo(1L);
        assertThat(kpis.organismCount()).isEqualTo(1); // Both use "Homo sapiens"
        assertThat(kpis.avgLength()).isEqualTo(400L); // (300 + 500) / 2
        assertThat(kpis.minLength()).isEqualTo(300);
        assertThat(kpis.maxLength()).isEqualTo(500);
    }

    @Test
    void getDashboardKpis_shouldReturnZerosWhenEmpty() {
        var kpis = repository.getDashboardKpis(null);

        assertThat(kpis).isNotNull();
        assertThat(kpis.totalProteins()).isEqualTo(0L);
        assertThat(kpis.avgLength()).isEqualTo(0L);
    }

    @Test
    void getEvidenceLevels_shouldMapLevelsToLabels() {
        entityManager.persist(createTestProtein("P1", "E1", true, 100, 1000, (short) 1)); // Protein level
        entityManager.persist(createTestProtein("P2", "E2", true, 100, 1000, (short) 2)); // Transcript level
        entityManager.persist(createTestProtein("P3", "E3", true, 100, 1000, (short) 1)); // Protein level
        entityManager.flush();

        var evidenceLevels = repository.getEvidenceLevels(null);

        assertThat(evidenceLevels).hasSize(2);

        assertThat(evidenceLevels).anySatisfy(dto -> {
            assertThat(dto.evidenceLevel()).isEqualTo(1);
            assertThat(dto.label()).isEqualTo("Protein level");
            assertThat(dto.count()).isEqualTo(2L);
        });

        assertThat(evidenceLevels).anySatisfy(dto -> {
            assertThat(dto.evidenceLevel()).isEqualTo(2);
            assertThat(dto.label()).isEqualTo("Transcript level");
            assertThat(dto.count()).isEqualTo(1L);
        });
    }

    @Test
    void getAnalyticsSubset_shouldReturnEmptySubsetWhenNoData() {
        var subset = repository.getAnalyticsSubset(null);

        assertThat(subset).isNotNull();
        assertThat(subset.count()).isEqualTo(0L);
        assertThat(subset.reviewedRatio()).isEqualTo(0L);
        assertThat(subset.lengthDistribution()).isEmpty();
        assertThat(subset.evidenceDistribution()).isEmpty();
    }

    @ParameterizedTest
    @MethodSource("filtersWithSeveralMatchesPerProtein")
    void filteredAnalytics_countAProteinThatMatchesSeveralTimesOnce(GeneSearchRequest filter) {
        var terms = Stream.of("GO:0000001", "GO:0000002")
                .map(id -> GoTerm.builder().goId(id).aspect('P').description(id).build()).toList();
        var keywords = Stream.of("Kinase", "ATP-binding").map(name -> Keyword.builder().name(name).build()).toList();
        terms.forEach(entityManager::persist);
        keywords.forEach(entityManager::persist);
        // The second protein matches each filter twice. Counting it twice also moves the average length.
        var one = createTestProtein("P1", "E1", false, 100, 1000, (short) 1);
        var two = createTestProtein("P2", "E2", true, 400, 4000, (short) 1);
        addMatches(one, terms.subList(0, 1), keywords.subList(0, 1));
        addMatches(two, terms, keywords);
        entityManager.persist(one);
        entityManager.persist(two);
        entityManager.persist(createTestProtein("P3", "E3", true, 900, 9000, (short) 1));
        entityManager.flush();
        var spec = GeneSpecification.fromRequest(filter);

        var kpis = repository.getDashboardKpis(spec);
        var evidence = repository.getEvidenceLevels(spec);
        var frequency = repository.getKeywordFrequency(10, spec);
        var subset = repository.getAnalyticsSubset(spec);

        assertThat(kpis.totalProteins()).isEqualTo(2);
        assertThat(kpis.reviewedCount()).isEqualTo(1);
        assertThat(kpis.avgLength()).isEqualTo(250);
        assertThat(evidence).extracting(EvidenceDistributionDto::count).containsExactly(2L);
        assertThat(frequency).extracting(KeywordFrequencyDto::keyword, KeywordFrequencyDto::count)
                .containsExactly(tuple("Kinase", 2L), tuple("ATP-binding", 1L));
        assertThat(subset.count()).isEqualTo(2);
    }

    static Stream<GeneSearchRequest> filtersWithSeveralMatchesPerProtein() {
        return Stream.of(
                GeneSearchRequest.builder().featureType("DOMAIN").build(),
                GeneSearchRequest.builder().featureType("Domain [FT]").build(),
                GeneSearchRequest.builder().goAspect("P").build(),
                GeneSearchRequest.builder().keywords(List.of("kinase", "binding")).build());
    }

    /** Gives the protein these terms and keywords, and one DOMAIN feature per term. */
    private static void addMatches(ProteinEntry protein, List<GoTerm> terms, List<Keyword> keywords) {
        protein.getGoTerms().addAll(terms);
        protein.getKeywords().addAll(keywords);
        terms.forEach(term -> protein.getFeatures().add(
                ProteinFeature.builder().protein(protein).featureType("DOMAIN").note(term.getGoId()).build()));
    }

    /**
     * Helper to create a valid ProteinEntry satisfying non-nullable constraints.
     */
    private ProteinEntry createTestProtein(String accession, String entryName, boolean reviewed,
                                           Integer length, Integer weight, Short evidenceLevel) {
        var protein = new ProteinEntry();
        protein.setAccession(accession);
        protein.setEntryName(entryName);
        protein.setReviewed(reviewed);
        protein.setOrganismName("Homo sapiens");
        protein.setTaxid(9606);
        protein.setLength(length);
        protein.setMolecularWeight(weight);
        protein.setEvidenceLevel(evidenceLevel);

        var now = Instant.now();
        protein.setCreatedAt(now);
        protein.setUpdatedAt(now);

        return protein;
    }
}