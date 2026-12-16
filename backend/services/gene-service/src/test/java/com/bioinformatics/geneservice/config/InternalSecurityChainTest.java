package com.bioinformatics.geneservice.config;

import com.bioinformatics.common.config.security.ServiceTokenMinter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Integration test for the gene-service {@code /internal/**} security chain (task 3.6).
 *
 * <p>Verifies the AC-8 matrix:
 * <ul>
 *   <li>No token → 401</li>
 *   <li>User token ({@code type=access}) → 403</li>
 *   <li>Service token with {@code catalog:read} scope → 200 (read endpoints)</li>
 *   <li>Service token with {@code catalog:write} scope → 200 (write endpoints)</li>
 *   <li>Service token with wrong scope → 403</li>
 * </ul>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = {
        "app.rate-limiter.enabled=false",
        "app.security.header-auth.enabled=true"
})
@AutoConfigureMockMvc
@AutoConfigureRestTestClient
class InternalSecurityChainTest {

    private static final String JWT_SECRET = "test-secret-key-at-least-32-characters-long";
    private static final String ISSUER = "bioinformatics-auth";
    private static final String INGESTION_PATH = "/internal/v1/protein-ingestions/{ingestionId}";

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
    static class InternalTestController {
        @GetMapping("/internal/v1/test/read")
        public ResponseEntity<String> read() {
            return ResponseEntity.ok("read-ok");
        }

        @PostMapping({INGESTION_PATH + "/entries", INGESTION_PATH + "/completion"})
        public ResponseEntity<String> write() {
            return ResponseEntity.ok("write-ok");
        }
    }

    private ServiceTokenMinter minter() {
        return new ServiceTokenMinter(JWT_SECRET, ISSUER, 300);
    }

    @Test
    void noToken_returns401() {
        restClient.get()
                .uri("/internal/v1/test/read")
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void userToken_returns403() {
        // User tokens (type=access) carry ROLE_ authorities, not SCOPE_catalog:*
        // The JwtDecoderConfig validator requires roles for access tokens.
        // We mint a token that looks like a user token to verify 403.
        var userToken = mintUserToken();
        restClient.get()
                .uri("/internal/v1/test/read")
                .header("Authorization", "Bearer " + userToken)
                .exchange()
                .expectStatus().isForbidden();
    }

    @Test
    void serviceTokenWithCatalogReadScope_returns200() {
        var token = minter().mint("import-service", "gene-service", "catalog:read", null);
        restClient.get()
                .uri("/internal/v1/test/read")
                .header("Authorization", "Bearer " + token)
                .exchange()
                .expectStatus().isOk();
    }

    @ParameterizedTest
    @ValueSource(strings = {"entries", "completion"})
    void serviceTokenWithCatalogWriteScope_returns200OnIngestionEndpoint(String operation) {
        var token = minter().mint("import-service", "gene-service", "catalog:write", null);
        restClient.post()
                .uri(INGESTION_PATH + "/" + operation, "b93740f1-dc33-476d-b918-aa20768dbc42")
                .header("Authorization", "Bearer " + token)
                .exchange()
                .expectStatus().isOk()
                .expectBody(String.class).isEqualTo("write-ok");
    }

    @ParameterizedTest
    @ValueSource(strings = {"entries", "completion"})
    void serviceTokenWithOnlyCatalogReadScope_returns403OnIngestionEndpoint(String operation) {
        var token = minter().mint("import-service", "gene-service", "catalog:read", null);
        restClient.post()
                .uri(INGESTION_PATH + "/" + operation, "b93740f1-dc33-476d-b918-aa20768dbc42")
                .header("Authorization", "Bearer " + token)
                .exchange()
                .expectStatus().isForbidden();
    }

    @Test
    void serviceTokenWithCatalogWriteScope_returns200OnReadEndpoint() {
        // A token with both scopes should work on both endpoints
        var token = minter().mint("import-service", "gene-service", "catalog:read catalog:write", null);
        restClient.get()
                .uri("/internal/v1/test/read")
                .header("Authorization", "Bearer " + token)
                .exchange()
                .expectStatus().isOk();
    }

    @Test
    void serviceTokenWithWrongScope_returns403() {
        // A token with a scope that doesn't match catalog:read or catalog:write
        var token = minter().mint("import-service", "gene-service", "other:scope", null);
        restClient.get()
                .uri("/internal/v1/test/read")
                .header("Authorization", "Bearer " + token)
                .exchange()
                .expectStatus().isForbidden();
    }

    @Test
    void serviceTokenWithWrongAudience_returns401() {
        // A token minted for a different audience should be rejected by the JwtDecoder
        var token = minter().mint("import-service", "other-service", "catalog:read", null);
        restClient.get()
                .uri("/internal/v1/test/read")
                .header("Authorization", "Bearer " + token)
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void expiredServiceToken_returns401() {
        // Mint a token with 0-second expiry (already expired)
        var expiredMinter = new ServiceTokenMinter(JWT_SECRET, ISSUER, 0);
        var token = expiredMinter.mint("import-service", "gene-service", "catalog:read", null);
        restClient.get()
                .uri("/internal/v1/test/read")
                .header("Authorization", "Bearer " + token)
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void serviceTokenWithActorSub_returns200() {
        var token = minter().mint("import-service", "gene-service", "catalog:read", "admin-user-123");
        restClient.get()
                .uri("/internal/v1/test/read")
                .header("Authorization", "Bearer " + token)
                .exchange()
                .expectStatus().isOk();
    }

    /**
     * Mints a user access token (type=access) with roles, simulating a user JWT.
     * This token will be rejected on /internal/** because it carries ROLE_ authorities,
     * not SCOPE_catalog:*.
     */
    private String mintUserToken() {
        var minter = new ServiceTokenMinter(JWT_SECRET, ISSUER, 300);
        // The minter always produces type=service tokens. To simulate a user token,
        // we need to create one with type=access. We use the ServiceTokenMinter's
        // underlying JWT structure but change the type claim.
        // Since ServiceTokenMinter hardcodes type=service, we build the token manually.
        return buildUserAccessToken();
    }

    private String buildUserAccessToken() {
        try {
            var now = new java.util.Date();
            var builder = new com.nimbusds.jwt.JWTClaimsSet.Builder()
                    .subject("user-123")
                    .audience("bioinformatics-dashboard-clients")
                    .issuer(ISSUER)
                    .issueTime(now)
                    .expirationTime(new java.util.Date(now.getTime() + 3600 * 1000))
                    .jwtID(java.util.UUID.randomUUID().toString())
                    .claim("type", "access")
                    .claim("roles", java.util.List.of("ADMIN", "USER"));

            var signedJWT = new com.nimbusds.jwt.SignedJWT(
                    new com.nimbusds.jose.JWSHeader(com.nimbusds.jose.JWSAlgorithm.HS256),
                    builder.build());

            var secret = JWT_SECRET.getBytes(java.nio.charset.StandardCharsets.UTF_8);
            if (secret.length < 32) {
                var padded = new byte[32];
                System.arraycopy(secret, 0, padded, 0, secret.length);
                secret = padded;
            }
            signedJWT.sign(new com.nimbusds.jose.crypto.MACSigner(secret));
            return signedJWT.serialize();
        } catch (com.nimbusds.jose.JOSEException e) {
            throw new RuntimeException("Failed to sign user token", e);
        }
    }
}
