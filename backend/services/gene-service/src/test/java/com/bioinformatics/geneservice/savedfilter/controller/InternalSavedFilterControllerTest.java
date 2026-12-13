package com.bioinformatics.geneservice.savedfilter.controller;

import com.bioinformatics.common.config.security.ServiceTokenMinter;
import com.bioinformatics.gene.model.v1.GeneSearchRequest;
import com.bioinformatics.gene.model.v1.SavedFilter;
import com.bioinformatics.geneservice.savedfilter.repository.SavedFilterRepository;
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
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.client.RestTestClient;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Integration test for the gene-service internal saved-filter endpoint (task 3.7).
 *
 * <p>Verifies the ownership/visibility contract against the RFC 8693 {@code act.sub} claim:
 * <ul>
 *   <li>Service token whose {@code act.sub} matches the filter owner → 200 + body</li>
 *   <li>Service token whose {@code act.sub} does not match the owner → 403</li>
 *   <li>Service token with no {@code act.sub} → 403 (fail closed)</li>
 *   <li>Filter does not exist → 404</li>
 *   <li>User token ({@code type=access}) → 403 (no {@code SCOPE_catalog:read})</li>
 *   <li>No token → 401</li>
 * </ul>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = {
        "app.rate-limiter.enabled=false",
        "app.security.header-auth.enabled=true"
})
@AutoConfigureMockMvc
@AutoConfigureRestTestClient
class InternalSavedFilterControllerTest {

    private static final String JWT_SECRET = "test-secret-key-at-least-32-characters-long";
    private static final String ISSUER = "bioinformatics-auth";
    private static final String OWNER = "admin-user-123";

    @Autowired
    RestTestClient restClient;

    @Autowired
    SavedFilterRepository repository;

    @TestConfiguration
    static class TestConfig {
        @Bean
        @Primary
        public CacheManager cacheManager() {
            return new NoOpCacheManager();
        }
    }

    @BeforeEach
    void setUp() {
        repository.deleteAll();
    }

    private ServiceTokenMinter minter() {
        return new ServiceTokenMinter(JWT_SECRET, ISSUER, 300);
    }

    private Long saveFilter() {
        var entity = com.bioinformatics.geneservice.savedfilter.entity.SavedFilter.builder()
                .owner(InternalSavedFilterControllerTest.OWNER)
                .name("internal-test-filter")
                .filterJson(GeneSearchRequest.builder().accession("ACC").build())
                .createdAt(Instant.now())
                .build();
        return repository.save(entity).getId();
    }

    @Test
    void actorMatchesOwner_returns200WithBody() {
        var id = saveFilter();

        var token = minter().mint("import-service", "gene-service", "catalog:read", OWNER);
        restClient.get()
                .uri("/internal/v1/saved-filters/{id}", id)
                .header("Authorization", "Bearer " + token)
                .exchange()
                .expectStatus().isOk()
                .expectBody(SavedFilter.class)
                .value(body -> {
                    assert body != null;
                    assertThat(body.id()).isEqualTo(id);
                    assertThat(body.name()).isEqualTo("internal-test-filter");
                });
    }

    @Test
    void actorDoesNotMatchOwner_returns403() {
        var id = saveFilter();

        var token = minter().mint("import-service", "gene-service", "catalog:read", "other-user-999");
        restClient.get()
                .uri("/internal/v1/saved-filters/{id}", id)
                .header("Authorization", "Bearer " + token)
                .exchange()
                .expectStatus().isForbidden();
    }

    @Test
    void missingActorSub_returns403() {
        var id = saveFilter();

        // No act.subclaim — the service must fail closed.
        var token = minter().mint("import-service", "gene-service", "catalog:read", null);
        restClient.get()
                .uri("/internal/v1/saved-filters/{id}", id)
                .header("Authorization", "Bearer " + token)
                .exchange()
                .expectStatus().isForbidden();
    }

    @Test
    void filterDoesNotExist_returns404() {
        var token = minter().mint("import-service", "gene-service", "catalog:read", OWNER);
        restClient.get()
                .uri("/internal/v1/saved-filters/{id}", 999_999L)
                .header("Authorization", "Bearer " + token)
                .exchange()
                .expectStatus().isNotFound();
    }

    @Test
    void userToken_returns403() {
        var id = saveFilter();

        var userToken = buildUserAccessToken();
        restClient.get()
                .uri("/internal/v1/saved-filters/{id}", id)
                .header("Authorization", "Bearer " + userToken)
                .exchange()
                .expectStatus().isForbidden();
    }

    @Test
    void noToken_returns401() {
        var id = saveFilter();

        restClient.get()
                .uri("/internal/v1/saved-filters/{id}", id)
                .exchange()
                .expectStatus().isUnauthorized();
    }

    /**
     * Mints a user access token ({@code type=access}) with roles, simulating a user JWT.
     * It is rejected on {@code /internal/**} because it carries {@code ROLE_} authorities,
     * not {@code SCOPE_catalog:*}.
     */
    private String buildUserAccessToken() {
        try {
            var now = new java.util.Date();
            var builder = new com.nimbusds.jwt.JWTClaimsSet.Builder()
                    .subject(InternalSavedFilterControllerTest.OWNER)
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
