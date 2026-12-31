package com.bioinformatics.geneservice;

import com.bioinformatics.gene.model.v1.GoTermUpsert;
import com.bioinformatics.gene.model.v1.ProteinEntryUpsert;
import com.bioinformatics.geneservice.catalog.entity.GoTerm;
import com.bioinformatics.geneservice.catalog.entity.Keyword;
import com.bioinformatics.geneservice.catalog.repository.ProteinEntryRepository;
import com.bioinformatics.geneservice.catalog.service.MergeAction;
import com.bioinformatics.geneservice.catalog.service.ProteinMergeService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cache.CacheManager;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Smoke test — verifies the Spring application context loads without errors.
 * Uses Testcontainers via the "test" profile (application-test.yml).
 * The tc: JDBC URL in application-test.yml auto-starts PostgreSQL via ContainerDatabaseDriver.
 */
@Testcontainers
@SpringBootTest(properties = "app.legacy-catalog.enabled=true")
class GeneServiceApplicationTests {

    @MockitoBean
    private CacheManager cacheManager;

    @Autowired
    private ProteinMergeService mergeService;

    @Autowired
    private ProteinEntryRepository entries;

    @Autowired
    private EntityManager entityManager;

    @Test
    void contextLoads() {
        // If this test passes, the Spring context wired correctly.
    }

    @Test
    @Transactional
    void mergeReusesSharedRowsAcrossAccessionsAndInsertsOnlyMissingRows() {
        var first = protein("P10001")
                .keywords(List.of("Shared keyword"))
                .goTerms(Set.of(new GoTermUpsert("GO:9000001", 'P', "Original description", null)))
                .build();
        mergeService.merge(first.accession(), first, "ing-1");
        entityManager.flush();
        entityManager.clear();

        var second = protein("P10002")
                .keywords(List.of("Shared keyword", "New keyword"))
                .goTerms(Set.of(
                        new GoTermUpsert("GO:9000001", null, "Updated description", null),
                        new GoTermUpsert("GO:9000002", 'F', "New description", "IEA")))
                .build();
        mergeService.merge(second.accession(), protein(second.accession()).build(), "ing-2");
        entityManager.flush();
        entityManager.clear();

        var result = mergeService.merge(second.accession(), second, "ing-3");
        assertThat(result.action()).isEqualTo(MergeAction.UPDATED);
        assertThat(result.newKeywords()).extracting(Keyword::getName).containsExactly("New keyword");
        assertThat(result.newGoTerms()).extracting(GoTerm::getGoId).containsExactly("GO:9000002");
        entityManager.flush();
        entityManager.clear();

        var original = entries.findByAccession(first.accession()).orElseThrow();
        var enriched = entries.findByAccession(second.accession()).orElseThrow();
        assertThat(enriched.getKeywords()).contains(original.getKeywords().getFirst()).hasSize(2);
        var sharedTerm = original.getGoTerms().iterator().next();
        assertThat(enriched.getGoTerms()).contains(sharedTerm).hasSize(2);
        assertThat(sharedTerm.getAspect()).isEqualTo('P');
        assertThat(sharedTerm.getDescription()).isEqualTo("Updated description");
        assertThat(mergeService.merge(second.accession(), second, "ing-4").action())
                .isEqualTo(MergeAction.UNCHANGED);
    }

    private ProteinEntryUpsert.ProteinEntryUpsertBuilder protein(String accession) {
        return ProteinEntryUpsert.builder()
                .accession(accession)
                .entryName(accession)
                .organismName("Homo sapiens")
                .taxid(9606)
                .length(100)
                .evidenceLevel((short) 1);
    }
}
