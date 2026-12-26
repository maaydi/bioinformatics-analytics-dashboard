package com.bioinformatics.geneservice.gene.service;

import com.bioinformatics.gene.model.v1.GeneSearchRequest;
import com.bioinformatics.gene.model.v1.ProteinSummaryDto;
import com.bioinformatics.geneservice.catalog.entity.GoTerm;
import com.bioinformatics.geneservice.catalog.entity.Keyword;
import com.bioinformatics.geneservice.catalog.entity.ProteinEntry;
import com.bioinformatics.geneservice.catalog.entity.ProteinFeature;
import com.bioinformatics.geneservice.providers.postgres.gene.service.PostgresGeneService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.cache.CacheManager;
import org.springframework.cache.support.NoOpCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/** Runs the local gene search on PostgreSQL, with proteins that match a filter more than once. */
@SpringBootTest
@Transactional
class PostgresGeneSearchIntegrationTest {

    @Autowired
    private PostgresGeneService service;
    @Autowired
    private EntityManager entityManager;

    @TestConfiguration
    static class NoCache {
        @Bean
        @Primary
        CacheManager cacheManager() {
            return new NoOpCacheManager();
        }
    }

    @BeforeEach
    void saveThreeProteinsWithTwoFeaturesTermsAndKeywords() {
        var terms = Stream.of("GO:9100001", "GO:9100002")
                .map(id -> GoTerm.builder().goId(id).aspect('P').description(id).build()).toList();
        var keywords = Stream.of("Search kinase", "Search binding")
                .map(name -> Keyword.builder().name(name).build()).toList();
        terms.forEach(entityManager::persist);
        keywords.forEach(entityManager::persist);
        IntStream.rangeClosed(1, 3).forEach(i -> {
            var protein = ProteinEntry.builder().accession("P9100" + i).entryName("SEARCH_" + i)
                    .organismName("Homo sapiens").taxid(9606).length(100).evidenceLevel((short) 1).build();
            protein.getGoTerms().addAll(terms);
            protein.getKeywords().addAll(keywords);
            IntStream.of(10, 50).forEach(start -> protein.getFeatures().add(
                    ProteinFeature.builder().protein(protein).featureType("DOMAIN").startPos(start).build()));
            entityManager.persist(protein);
        });
        entityManager.flush();
        entityManager.clear();
    }

    @ParameterizedTest
    @MethodSource("filtersWithSeveralMatchesPerProtein")
    void returnsAndCountsEachProteinOnce(String featureType, String goAspect, List<String> keywords) {
        var filter = GeneSearchRequest.builder().entryName("SEARCH_").size(2)
                .featureType(featureType).goAspect(goAspect).keywords(keywords);

        var first = service.searchGenes(filter.page(0).build());
        var second = service.searchGenes(filter.page(1).build());

        assertThat(first.content()).extracting(ProteinSummaryDto::accession).containsExactly("P91001", "P91002");
        assertThat(second.content()).extracting(ProteinSummaryDto::accession).containsExactly("P91003");
        assertThat(first.totalElements()).isEqualTo(3);
        assertThat(service.count(filter.build())).isEqualTo(3);
    }

    @Test
    void findsTheTypesOfAUniProtGroup() {
        var protein = ProteinEntry.builder().accession("P91004").entryName("SEARCH_4")
                .organismName("Homo sapiens").taxid(9606).length(100).evidenceLevel((short) 1).build();
        protein.getFeatures().add(ProteinFeature.builder().protein(protein).featureType("HELIX").build());
        entityManager.persist(protein);
        entityManager.flush();

        var found = service.searchGenes(GeneSearchRequest.builder().entryName("SEARCH_").featureType("Any")
                .page(0).size(10).build());

        assertThat(found.content()).extracting(ProteinSummaryDto::accession).containsExactly("P91004");
    }

    static Stream<Arguments> filtersWithSeveralMatchesPerProtein() {
        return Stream.of(
                Arguments.of("DOMAIN", null, null),
                Arguments.of("Domain [FT]", null, null),
                Arguments.of(null, "P", null),
                Arguments.of(null, null, List.of("search kinase", "search binding")));
    }
}
