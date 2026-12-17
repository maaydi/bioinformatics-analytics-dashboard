package com.bioinformatics.geneservice.config;

import com.bioinformatics.common.config.security.ServiceTokenMinter;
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
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.List;
import java.util.UUID;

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

    @Autowired
    RestTestClient restClient;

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

        @GetMapping("/internal/v1/test/read")
        public ResponseEntity<String> internalRead() {
            return ResponseEntity.ok("read-ok");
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
        restClient.get()
                .uri("/internal/v1/test/read")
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
    void forgedXUserIdWithValidServiceTokenOnInternal_returns200() {
        var token = new ServiceTokenMinter(JWT_SECRET, ISSUER, 300)
                .mint("import-service", "gene-service", "catalog:read", null);

        restClient.get()
                .uri("/internal/v1/test/read")
                .header("Authorization", "Bearer " + token)
                .header("X-User-Id", "spoofed-admin")
                .header("X-User-Role", "ADMIN")
                .exchange()
                .expectStatus().isOk()
                .expectBody(String.class).isEqualTo("read-ok");
    }

    // ── AC-8 matrix on internal endpoints (401 / 403 / 200) ─────────────────

    @Test
    void ac8_noTokenOnInternal_returns401() {
        restClient.get()
                .uri("/internal/v1/test/read")
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void ac8_userTokenOnInternal_returns403() {
        var userToken = buildUserAccessToken("user-123", List.of("ADMIN", "USER"));

        restClient.get()
                .uri("/internal/v1/test/read")
                .header("Authorization", "Bearer " + userToken)
                .exchange()
                .expectStatus().isForbidden();
    }

    @Test
    void ac8_validServiceTokenOnInternal_returns200() {
        var token = new ServiceTokenMinter(JWT_SECRET, ISSUER, 300)
                .mint("import-service", "gene-service", "catalog:read", null);

        restClient.get()
                .uri("/internal/v1/test/read")
                .header("Authorization", "Bearer " + token)
                .exchange()
                .expectStatus().isOk()
                .expectBody(String.class).isEqualTo("read-ok");
    }

    // ── Expired and wrong-audience service tokens rejected ──────────────────

    @Test
    void expiredServiceTokenOnInternal_returns401() {
        var expiredMinter = new ServiceTokenMinter(JWT_SECRET, ISSUER, 0);
        var token = expiredMinter.mint("import-service", "gene-service", "catalog:read", null);

        restClient.get()
                .uri("/internal/v1/test/read")
                .header("Authorization", "Bearer " + token)
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void wrongAudienceServiceTokenOnInternal_returns401() {
        var token = new ServiceTokenMinter(JWT_SECRET, ISSUER, 300)
                .mint("import-service", "other-service", "catalog:read", null);

        restClient.get()
                .uri("/internal/v1/test/read")
                .header("Authorization", "Bearer " + token)
                .exchange()
                .expectStatus().isUnauthorized();
    }

    // ── Helper ──────────────────────────────────────────────────────────────

    /**
     * Builds a user access token ({@code type=access}) with the given subject and roles,
     * signed with the shared HMAC secret.
     */
    private static String buildUserAccessToken(String subject, List<String> roles) {
        try {
            var now = new Date();
            var claims = new JWTClaimsSet.Builder()
                    .subject(subject)
                    .audience(USER_AUDIENCE)
                    .issuer(ISSUER)
                    .issueTime(now)
                    .expirationTime(new Date(now.getTime() + 3600 * 1000))
                    .jwtID(UUID.randomUUID().toString())
                    .claim("type", "access")
                    .claim("roles", roles)
                    .build();

            var signedJWT = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
            var secret = JWT_SECRET.getBytes(StandardCharsets.UTF_8);
            if (secret.length < 32) {
                var padded = new byte[32];
                System.arraycopy(secret, 0, padded, 0, secret.length);
                secret = padded;
            }
            signedJWT.sign(new MACSigner(secret));
            return signedJWT.serialize();
        } catch (JOSEException e) {
            throw new RuntimeException("Failed to sign user token", e);
        }
    }
}
