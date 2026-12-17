package com.bioinformatics.analyticsservice.controller;

import com.bioinformatics.analyticsservice.models.*;
import com.bioinformatics.analyticsservice.models.compare.AnalyticsSubsetDto;
import com.bioinformatics.analyticsservice.models.compare.CompareRequestDto;
import com.bioinformatics.analyticsservice.models.compare.CompareResponseDto;
import com.bioinformatics.analyticsservice.providers.postgres.service.PostgresFilteredAnalyticsService;
import com.bioinformatics.common.exception.ErrorResponse;
import com.bioinformatics.gene.model.v1.GeneSearchRequest;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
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
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.client.RestTestClient;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;

import static com.bioinformatics.shared.models.security.AppClaims.ROLES;
import static com.bioinformatics.shared.models.security.AppClaims.TYPE;
import static com.bioinformatics.shared.models.security.Constants.BEARER;
import static com.bioinformatics.shared.models.security.Constants.USER_ROLE;
import static com.bioinformatics.shared.models.security.TypeClaimValue.ACCESS_TOKEN;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@AutoConfigureRestTestClient
class FilteredAnalyticsControllerIntegrationTest {

    private static final String JWT_SECRET = "test-signing-secret-for-jwt-32bytes";
    private static final String JWT_ISSUER = "bioinformatics-auth";
    private static final String JWT_AUDIENCE = "bioinformatics-dashboard-clients";

    // A valid empty/default request payload to satisfy canonical constructor properties
    private final GeneSearchRequest emptySearchRequest = new GeneSearchRequest(
            null, null, null, null, null, null, null, null, null, null,
            null, null, null, null, null, null, null, null, null, null,
            null, null, null
    );

    @Autowired
    private RestTestClient restClient;
    @MockitoSpyBean
    private PostgresFilteredAnalyticsService analyticsService;

    @TestConfiguration
    static class CacheTestConfig {
        @Bean
        @Primary
        public CacheManager cacheManager() {
            return new NoOpCacheManager();
        }
    }

    @Test
    void getDashboardKpis_returnsExpectedContractShape() {
        var dto = new DashboardKpisDto(1000L, 600L, 400L, 80, 80, 360, 40643L, 2, 35213);
        when(analyticsService.getDashboardKpis(any(GeneSearchRequest.class))).thenReturn(dto);

        restClient.post()
                .uri("/api/v1/analytics/filters/dashboard-kpis")
                .header(HttpHeaders.AUTHORIZATION, BEARER + userJwt())
                .body(emptySearchRequest)
                .exchange()
                .expectStatus().isOk()
                .expectBody(DashboardKpisDto.class)
                .consumeWith(result -> {
                    var body = result.getResponseBody();
                    assertThat(body).isNotNull();
                    assertThat(body.totalProteins()).isEqualTo(1000L);
                    assertThat(body.unreviewedCount()).isEqualTo(400L);
                    assertThat(body.maxLength()).isEqualTo(35213);
                });
    }

    @Test
    void getLengthHistogram_returnsBucketList() {
        var dto = new LengthHistogramBucketDto(1, 0L, 100L, 12000L);
        when(analyticsService.getLengthHistogram(any(GeneSearchRequest.class))).thenReturn(List.of(dto));

        restClient.post()
                .uri("/api/v1/analytics/filters/length-histogram")
                .header(HttpHeaders.AUTHORIZATION, BEARER + userJwt())
                .body(emptySearchRequest)
                .exchange()
                .expectStatus().isOk()
                .expectBody(new ParameterizedTypeReference<List<LengthHistogramBucketDto>>() {
                })
                .consumeWith(result -> {
                    var body = result.getResponseBody();
                    assertThat(body).isNotNull();
                    assertThat(body).containsExactly(dto);
                });
    }

    @Test
    void getByOrganism_withValidLimit_returnsTopOrganisms() {
        var dto = new OrganismCountDto("Homo sapiens (Human)", 9606, 20581, 20581, 0, 480);
        when(analyticsService.getByOrganism(eq(50), any(GeneSearchRequest.class))).thenReturn(List.of(dto));

        restClient.post()
                .uri("/api/v1/analytics/filters/by-organism?limit=50")
                .header(HttpHeaders.AUTHORIZATION, BEARER + userJwt())
                .body(emptySearchRequest)
                .exchange()
                .expectStatus().isOk()
                .expectBody(new ParameterizedTypeReference<List<OrganismCountDto>>() {
                })
                .consumeWith(result -> {
                    var body = result.getResponseBody();
                    assertThat(body).isNotNull();
                    assertThat(body).containsExactly(dto);
                });
    }

    @Test
    void getReviewedRatioAndEvidenceLevels_returnExpectedCollections() {
        var ratio = new ReviewedRatioDto(true, 570000L);
        var evidence = new EvidenceDistributionDto(1, "Protein level", 400000L);

        when(analyticsService.getReviewedRatio(any(GeneSearchRequest.class))).thenReturn(List.of(ratio));
        when(analyticsService.getEvidenceLevels(any(GeneSearchRequest.class))).thenReturn(List.of(evidence));

        restClient.post()
                .uri("/api/v1/analytics/filters/reviewed-ratio")
                .header(HttpHeaders.AUTHORIZATION, BEARER + userJwt())
                .body(emptySearchRequest)
                .exchange()
                .expectStatus().isOk()
                .expectBody(new ParameterizedTypeReference<List<ReviewedRatioDto>>() {
                })
                .consumeWith(result -> {
                    var body = result.getResponseBody();
                    assertThat(body).isNotNull();
                    assertThat(body).containsExactly(ratio);
                });

        restClient.post()
                .uri("/api/v1/analytics/filters/evidence-levels")
                .header(HttpHeaders.AUTHORIZATION, BEARER + userJwt())
                .body(emptySearchRequest)
                .exchange()
                .expectStatus().isOk()
                .expectBody(new ParameterizedTypeReference<List<EvidenceDistributionDto>>() {
                })
                .consumeWith(result -> {
                    var body = result.getResponseBody();
                    assertThat(body).isNotNull();
                    assertThat(body).containsExactly(evidence);
                });
    }

    @Test
    void getKeywordFrequency_withValidLimit_returnsRankedKeywords() {
        var dto = new KeywordFrequencyDto("Kinase", 18000L);
        when(analyticsService.getKeywordFrequency(eq(100), any(GeneSearchRequest.class))).thenReturn(List.of(dto));

        restClient.post()
                .uri("/api/v1/analytics/filters/keyword-frequency?limit=100")
                .header(HttpHeaders.AUTHORIZATION, BEARER + userJwt())
                .body(emptySearchRequest)
                .exchange()
                .expectStatus().isOk()
                .expectBody(new ParameterizedTypeReference<List<KeywordFrequencyDto>>() {
                })
                .consumeWith(result -> {
                    var body = result.getResponseBody();
                    assertThat(body).isNotNull();
                    assertThat(body).containsExactly(dto);
                });
    }

    @Test
    void getProteinLengthWeightCount_returnsExpectedList() {
        // Since fields are dynamic, an empty tracking list safely validates the response structure
        when(analyticsService.getProteinLengthWeightCount(any(GeneSearchRequest.class))).thenReturn(List.of());

        restClient.post()
                .uri("/api/v1/analytics/filters/length-weight")
                .header(HttpHeaders.AUTHORIZATION, BEARER + userJwt())
                .body(emptySearchRequest)
                .exchange()
                .expectStatus().isOk()
                .expectBody(new ParameterizedTypeReference<List<ProteinLengthWeightCount>>() {
                })
                .consumeWith(result -> {
                    var body = result.getResponseBody();
                    assertThat(body).isNotNull();
                    assertThat(body).isEmpty();
                });
    }

    @Test
    void compare_returnsExpectedSubsets() {
        var compareRequest = new CompareRequestDto(emptySearchRequest, emptySearchRequest);
        var subsetA = new AnalyticsSubsetDto(10L, 500L, 8L, 80L, List.of(), List.of());
        var subsetB = new AnalyticsSubsetDto(20L, 400L, 10L, 50L, List.of(), List.of());
        var responseDto = new CompareResponseDto(subsetA, subsetB);

        doReturn(responseDto).when(analyticsService).compare(any(CompareRequestDto.class));

        restClient.post()
                .uri("/api/v1/analytics/filters/compare")
                .header(HttpHeaders.AUTHORIZATION, BEARER + userJwt())
                .body(compareRequest)
                .exchange()
                .expectStatus().isOk()
                .expectBody(CompareResponseDto.class)
                .consumeWith(result -> {
                    var body = result.getResponseBody();
                    assertThat(body).isNotNull();
                    assertThat(body.subsetA().count()).isEqualTo(10L);
                    assertThat(body.subsetB().count()).isEqualTo(20L);
                });
    }

    @Test
    void getByOrganism_withInvalidLimit_returnsBadRequestWithoutServiceCall() {
        restClient.post()
                .uri("/api/v1/analytics/filters/by-organism?limit=201") // Limit max is 200
                .header(HttpHeaders.AUTHORIZATION, BEARER + userJwt())
                .body(emptySearchRequest)
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody(ErrorResponse.class)
                .consumeWith(result -> {
                    var body = result.getResponseBody();
                    assertThat(body).isNotNull();
                    assertThat(body.status()).isEqualTo(400);
                    assertThat(body.message()).contains("Limit should be lower than 201");
                });

        verifyNoInteractions(analyticsService);
    }

    @Test
    void getKeywordFrequency_withInvalidLimit_returnsBadRequestWithoutServiceCall() {
        restClient.post()
                .uri("/api/v1/analytics/filters/keyword-frequency?limit=501") // Limit max is 500
                .header(HttpHeaders.AUTHORIZATION, BEARER + userJwt())
                .body(emptySearchRequest)
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody(ErrorResponse.class)
                .consumeWith(result -> {
                    var body = result.getResponseBody();
                    assertThat(body).isNotNull();
                    assertThat(body.status()).isEqualTo(400);
                    assertThat(body.message()).contains("Limit should be lower than 501");
                });

        verifyNoInteractions(analyticsService);
    }

    private static String userJwt() {
        return jwt("analytics_user", List.of(USER_ROLE));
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
