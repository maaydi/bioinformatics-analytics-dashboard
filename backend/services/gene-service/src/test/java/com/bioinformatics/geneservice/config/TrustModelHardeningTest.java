package com.bioinformatics.geneservice.config;

import com.bioinformatics.common.config.security.ServiceTokenMinter;
import com.bioinformatics.geneservice.providers.uniprotkb.service.UniProtApiClient;
import com.bioinformatics.geneservice.providers.uniprotkb.uniprot.UniProtApiPage;
import com.bioinformatics.shared.models.security.UserPrincipal;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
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
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.bioinformatics.shared.models.security.Constants.API_DATA_PROVIDER;
import static com.bioinformatics.shared.models.security.Constants.DATA_PROVIDER_HEADER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.when;

/**
 * Task 3.10 — Trust-model hardening tests (P3 exit state).
 *
 * <p>Verifies that when {@code app.security.header-auth.enabled=false} (the P3 exit state),
 * forged {@code X-User-*} headers are completely ignored and only JWT bearer tokens
 * are accepted for authentication.
 *
 * <p>Covers:
 * <ul>
 *   <li>Spoofed {@code X-User-Id} without JWT → 401 (public and internal endpoints)</li>
 *   <li>Spoofed {@code X-User-Id} with valid JWT → JWT identity wins</li>
 *   <li>AC-8 matrix: 401 / 403 / 200 on internal endpoints</li>
 *   <li>Expired and wrong-audience service tokens rejected</li>
 * </ul>
 *
 * <p>The 404 half of the AC-8 matrix (gateway denies {@code /internal/**} and
 * {@code /{service-id}/**}) is covered by
 * {@code InboundHeaderSanitizationTests} in the api-gateway module.
 *
 * <p>See ARCH-002 §3.5 (Trust model) and AC-8 / AC-11.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = {
        "app.rate-limiter.enabled=false",
        "app.security.header-auth.enabled=false"
})
@AutoConfigureMockMvc
@AutoConfigureRestTestClient
class TrustModelHardeningTest {

    private static final String JWT_SECRET = "test-secret-key-at-least-32-characters-long";
    private static final String ISSUER = "bioinformatics-auth";
    private static final String USER_AUDIENCE = "bioinformatics-dashboard-clients";
    private static final String EXPORT_COUNT_SCOPE = "catalog:export-count";

    @Autowired
    RestTestClient restClient;

    @MockitoBean(enforceOverride = true)
    UniProtApiClient uniProtApiClient;

    @TestConfiguration
    static class TestConfig {
        @Bean
        @Primary
        public CacheManager cacheManager() {
            return new NoOpCacheManager();
        }
    }

    @TestConfiguration
    @RestController
    static class TestEndpoints {

        @GetMapping("/api/test/principal")
        public ResponseEntity<String> principal(Authentication authentication) {
            if (authentication != null && authentication.getPrincipal() instanceof UserPrincipal up) {
                return ResponseEntity.ok(up.id());
            }
            return ResponseEntity.ok("anonymous");
        }
    }

    // ── Spoofed X-User-Id without JWT → 401 ─────────────────────────────────

    @Test
    void forgedXUserIdWithoutJwtOnPublicEndpoint_returns401() {
        restClient.get()
                .uri("/api/test/principal")
                .header("X-User-Id", "spoofed-admin")
                .header("X-User-Role", "ADMIN")
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void forgedXUserIdWithoutJwtOnInternalEndpoint_returns401() {
        postExportCount()
                .header("X-User-Id", "spoofed-admin")
                .header("X-User-Role", "ADMIN")
                .exchange()
                .expectStatus().isUnauthorized();
    }

    // ── Spoofed X-User-Id with valid JWT → JWT identity wins ────────────────

    @Test
    void forgedXUserIdWithValidJwtOnPublicEndpoint_jwtIdentityWins() {
        var jwt = buildUserAccessToken("verified-user", List.of("USER"));

        restClient.get()
                .uri("/api/test/principal")
                .header("Authorization", "Bearer " + jwt)
                .header("X-User-Id", "spoofed-admin")
                .header("X-User-Role", "ADMIN")
                .exchange()
                .expectStatus().isOk()
                .expectBody(String.class).isEqualTo("verified-user");
    }

    @Test
    void exportCountWithValidServiceToken_usesRequestedProviderDespiteForgedIdentity() {
        var token = new ServiceTokenMinter(JWT_SECRET, ISSUER, 300)
                .mint("export-service", "gene-service", EXPORT_COUNT_SCOPE, "initiator");
        when(uniProtApiClient.fetchPage(argThat(request -> "P12345".equals(request.accession())), isNull()))
                .thenReturn(new UniProtApiPage(List.of(), false, null, 42L));

        postExportCount()
                .header("Authorization", "Bearer " + token)
                .header(DATA_PROVIDER_HEADER, API_DATA_PROVIDER)
                .header("X-User-Id", "spoofed-admin")
                .header("X-User-Role", "ADMIN")
                .exchange()
                .expectStatus().isOk()
                .expectBody(Long.class).isEqualTo(42L);
    }

    // ── AC-8 matrix on internal endpoints (401 / 403 / 200) ─────────────────

    @Test
    void ac8_noTokenOnInternal_returns401() {
        postExportCount()
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void ac8_userTokenOnInternal_returns403() {
        var userToken = buildUserAccessToken("user-123", List.of("ADMIN", "USER"));

        postExportCount()
                .header("Authorization", "Bearer " + userToken)
                .exchange()
                .expectStatus().isForbidden();
    }

    @Test
    void otherCatalogScopeCannotAccessExportCount() {
        var token = new ServiceTokenMinter(JWT_SECRET, ISSUER, 300)
                .mint("import-service", "gene-service", "catalog:read catalog:write", null);

        postExportCount()
                .header("Authorization", "Bearer " + token)
                .exchange()
                .expectStatus().isForbidden();
    }

    // ── Expired and wrong-audience service tokens rejected ──────────────────

    @Test
    void expiredServiceTokenOnInternal_returns401() {
        var now = Instant.now();
        var token = sign(new JWTClaimsSet.Builder()
                .subject("export-service")
                .audience("gene-service")
                .issuer(ISSUER)
                .issueTime(Date.from(now.minusSeconds(600)))
                .expirationTime(Date.from(now.minusSeconds(300)))
                .claim("type", "service")
                .claim("scope", EXPORT_COUNT_SCOPE)
                .build());

        postExportCount()
                .header("Authorization", "Bearer " + token)
                .exchange()
                .expectStatus().isUnauthorized()
                .expectHeader().value(HttpHeaders.WWW_AUTHENTICATE,
                        value -> assertThat(value).contains("Jwt expired at"));
    }

    @Test
    void wrongAudienceServiceTokenOnInternal_returns401() {
        var token = new ServiceTokenMinter(JWT_SECRET, ISSUER, 300)
                .mint("export-service", "other-service", EXPORT_COUNT_SCOPE, null);

        postExportCount()
                .header("Authorization", "Bearer " + token)
                .exchange()
                .expectStatus().isUnauthorized();
    }

    // ── Helper ──────────────────────────────────────────────────────────────

    private RestTestClient.RequestHeadersSpec<?> postExportCount() {
        return restClient.post()
                .uri("/internal/v1/exports/gene-count")
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("accession", "P12345", "page", 0, "size", 10));
    }

    /**
     * Builds a user access token ({@code type=access}) with the given subject and roles,
     * signed with the shared HMAC secret.
     */
    private static String buildUserAccessToken(String subject, List<String> roles) {
        var now = Instant.now();
        return sign(new JWTClaimsSet.Builder()
                .subject(subject)
                .audience(USER_AUDIENCE)
                .issuer(ISSUER)
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plusSeconds(3600)))
                .jwtID(UUID.randomUUID().toString())
                .claim("type", "access")
                .claim("roles", roles)
                .build());
    }

    private static String sign(JWTClaimsSet claims) {
        try {
            var signedJWT = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
            signedJWT.sign(new MACSigner(JWT_SECRET.getBytes(StandardCharsets.UTF_8)));
            return signedJWT.serialize();
        } catch (JOSEException e) {
            throw new IllegalStateException("Failed to sign test token", e);
        }
    }
}
