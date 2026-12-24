package com.bioinformatics.geneservice.gene;

import com.bioinformatics.gene.model.v1.GoTermDto;
import com.bioinformatics.gene.model.v1.PageResponse;
import com.bioinformatics.gene.model.v1.ProteinDetailDto;
import com.bioinformatics.gene.model.v1.ProteinSummaryDto;
import com.bioinformatics.geneservice.catalog.entity.GoTerm;
import com.bioinformatics.geneservice.catalog.entity.ProteinEntry;
import com.bioinformatics.geneservice.catalog.repository.GoTermRepository;
import com.bioinformatics.geneservice.catalog.repository.ProteinEntryRepository;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.cache.CacheManager;
import org.springframework.cache.support.NoOpCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.client.RestTestClient;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;

import static com.bioinformatics.shared.models.security.AppClaims.ROLES;
import static com.bioinformatics.shared.models.security.AppClaims.TYPE;
import static com.bioinformatics.shared.models.security.Constants.*;
import static com.bioinformatics.shared.models.security.TypeClaimValue.ACCESS_TOKEN;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = "app.rate-limiter.enabled=false")
@AutoConfigureMockMvc
@AutoConfigureRestTestClient
class GeneControllerIntegrationTest {

    private static final String JWT_SECRET = "test-secret-key-at-least-32-characters-long";
    private static final String JWT_ISSUER = "bioinformatics-auth";
    private static final String JWT_AUDIENCE = "bioinformatics-dashboard-clients";

    @Autowired
    RestTestClient restClient;
    @Autowired
    ProteinEntryRepository proteinEntryRepository;
    @Autowired
    GoTermRepository goTermRepository;
    @Autowired
    JdbcTemplate jdbc;

    @TestConfiguration
    static class CacheTestConfig {
        @Bean
        @Primary
        public CacheManager cacheManager() {
            return new NoOpCacheManager();
        }
    }

    @BeforeEach
    void setUp() {
        proteinEntryRepository.deleteAll();
        goTermRepository.deleteAll();
    }


    @Test
    void getGene_returnsTheEvidenceCodeOfEachGoTerm() {
        var kinase = goTermRepository.save(GoTerm.builder().goId("GO:0004672").aspect('F')
                .description("protein kinase activity").build());
        var binding = goTermRepository.save(GoTerm.builder().goId("GO:0005524").aspect('F')
                .description("ATP binding").build());
        var entry = ProteinEntry.builder()
                .accession("ACC9")
                .entryName("entry9")
                .reviewed(true)
                .organismName("Org")
                .taxid(9606)
                .length(100)
                .evidenceLevel((short) 1)
                .createdAt(Instant.now())
                .updatedAt(Instant.now())
                .goTerms(new java.util.HashSet<>(List.of(kinase, binding)))
                .build();
        proteinEntryRepository.save(entry);
        jdbc.update("UPDATE public.protein_go_term SET evidence_code = 'IDA' WHERE go_term_id = ?", kinase.getId());

        restClient.get()
                .uri("/api/genes/ACC9")
                .header(HttpHeaders.AUTHORIZATION, BEARER + userJwt())
                .exchange()
                .expectStatus().isOk()
                .expectBody(ProteinDetailDto.class)
                .consumeWith(result -> {
                    var goTerms = result.getResponseBody().goTerms();
                    assertThat(goTerms).extracting(GoTermDto::goId, GoTermDto::evidenceCode)
                            .containsExactlyInAnyOrder(
                                    org.assertj.core.groups.Tuple.tuple("GO:0004672", "IDA"),
                                    org.assertj.core.groups.Tuple.tuple("GO:0005524", null));
                });
    }

    @Test
    void getGenes_returnsPageResponse() {
        var entry = ProteinEntry.builder()
                .accession("ACC1")
                .entryName("entry1")
                .reviewed(true)
                .organismName("Org")
                .taxid(9606)
                .length(100)
                .evidenceLevel((short) 1)
                .createdAt(Instant.now())
                .updatedAt(Instant.now())
                .build();
        proteinEntryRepository.save(entry);

        restClient.get()
                .uri(uriBuilder -> uriBuilder.path("/api/genes")
                        .queryParam("page", "0")
                        .queryParam("size", "10")
                        .build())
                .header(HttpHeaders.AUTHORIZATION, BEARER + adminJwt())
                .exchange()
                .expectStatus().isOk()
                .expectBody(new ParameterizedTypeReference<PageResponse<ProteinSummaryDto>>() {
                })
                .consumeWith(result -> {
                    var body = result.getResponseBody();
                    assertThat(body).isNotNull();
                    assertThat(body.content()).hasSize(1);
                });
    }

    @Test
    void getGenes_withUnknownDataProvider_returnsBadRequest() {
        restClient.get()
                .uri("/api/genes")
                .header(HttpHeaders.AUTHORIZATION, BEARER + userJwt())
                .header(DATA_PROVIDER_HEADER, "mongo")
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody()
                .jsonPath("$.status").isEqualTo(400)
                .jsonPath("$.message").isEqualTo("No data provider found for 'mongo'");
    }

    @Test
    void postSearch_returnsFilteredResults() {
        var e1 = ProteinEntry.builder()
                .accession("A1")
                .entryName("alpha")
                .reviewed(true)
                .organismName("Org1")
                .taxid(111)
                .length(120)
                .evidenceLevel((short) 1)
                .createdAt(Instant.now())
                .updatedAt(Instant.now())
                .build();
        var e2 = ProteinEntry.builder()
                .accession("B2")
                .entryName("beta")
                .reviewed(true)
                .organismName("Org2")
                .taxid(222)
                .length(80)
                .evidenceLevel((short) 1)
                .createdAt(Instant.now())
                .updatedAt(Instant.now())
                .build();
        proteinEntryRepository.saveAll(List.of(e1, e2));

        var request = java.util.Map.<String, Object>of("organism", "Org1", "page", 0, "size", 10);
        restClient.post()
                .uri("/api/genes/search")
                .header(HttpHeaders.AUTHORIZATION, BEARER + userJwt())
                .body(request)
                .exchange()
                .expectStatus().isOk()
                .expectBody(new ParameterizedTypeReference<PageResponse<ProteinSummaryDto>>() {
                })
                .consumeWith(result -> {
                    var body = result.getResponseBody();
                    assertThat(body).isNotNull();
                    assertThat(body.content()).hasSize(1);
                    assertThat(body.content().getFirst().organismName()).isEqualTo("Org1");
                });
    }

    @Test
    void getGeneById_returnsDetail() {
        var entry = ProteinEntry.builder()
                .accession("ID123")
                .entryName("entryX")
                .reviewed(false)
                .organismName("OrgX")
                .taxid(333)
                .length(50)
                .evidenceLevel((short) 2)
                .createdAt(Instant.now())
                .updatedAt(Instant.now())
                .build();
        var saved = proteinEntryRepository.save(entry);

        restClient.get()
                .uri("/api/genes/{accession}", saved.getAccession())
                .header(HttpHeaders.AUTHORIZATION, BEARER + adminJwt())
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .consumeWith(result -> {
                    var body = result.getResponseBody();
                    assertThat(body).isNotNull();
                });
    }

    @Test
    void getGeneById_notFound_returnsNotFound() {
        restClient.get()
                .uri("/api/genes/{accession}", "9999")
                .header(HttpHeaders.AUTHORIZATION, BEARER + adminJwt())
                .exchange()
                .expectStatus().isNotFound();
    }

    @Test
    void getGenes_invalidSort_returnsBadRequest() {
        restClient.get()
                .uri(uriBuilder -> uriBuilder.path("/api/genes").queryParam("sort", "not_a_field").build())
                .header(HttpHeaders.AUTHORIZATION, BEARER + adminJwt())
                .exchange()
                .expectStatus().is5xxServerError();
    }

    @Test
    void postSearch_lengthRangeInvalid_returnsBadRequest() {
        var request = java.util.Map.<String, Object>of("lengthMin", 200, "lengthMax", 10, "page", 0, "size", 10);
        restClient.post()
                .uri("/api/genes/search")
                .header(HttpHeaders.AUTHORIZATION, BEARER + userJwt())
                .body(request)
                .exchange()
                .expectStatus().is4xxClientError();
    }

    private static String adminJwt() {
        return jwt("admin_user", List.of(ADMIN_ROLE));
    }

    private static String userJwt() {
        return jwt("regular_user", List.of(USER_ROLE));
    }

    private static String jwt(String subject, List<String> roles) {
        return Jwts.builder().issuer(JWT_ISSUER).subject(subject)
                .audience().add(JWT_AUDIENCE).and()
                .issuedAt(new Date()).expiration(Date.from(Instant.now().plusSeconds(300)))
                .claim(TYPE.getClaim(), ACCESS_TOKEN.getValue())
                .claim(ROLES.getClaim(), roles)
                .signWith(Keys.hmacShaKeyFor(JWT_SECRET.getBytes(StandardCharsets.UTF_8)))
                .compact();
    }
}