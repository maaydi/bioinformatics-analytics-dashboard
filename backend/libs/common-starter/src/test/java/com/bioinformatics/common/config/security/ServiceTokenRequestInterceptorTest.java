package com.bioinformatics.common.config.security;

import com.bioinformatics.common.config.correlation.FeignCorrelationAutoConfiguration;
import com.bioinformatics.common.config.jwt.JwtDecoderConfig;
import com.bioinformatics.common.correlation.CorrelationContext;
import com.bioinformatics.shared.models.security.UserPrincipal;
import com.nimbusds.jwt.SignedJWT;
import feign.*;
import feign.Target.HardCodedTarget;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class ServiceTokenRequestInterceptorTest {
    private static final String CALLER = "import-service";
    private static final String TARGET = "gene-service";
    private static final String TARGET_URL = "http://" + TARGET;
    private static final String SCOPE = "catalog:read";
    private static final String INTERNAL_PATH = "/internal/v1/saved-filters/42";
    private static final String AUTHORIZATION = "Authorization";

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
        MDC.remove(CorrelationContext.MDC_KEY);
    }

    @Test
    void feignSendsCorrelationAndServiceTokenWithTheAuthenticatedActor() {
        var authorities = AuthorityUtils.createAuthorityList("ROLE_ADMIN");
        var jwt = Jwt.withTokenValue("admin-jwt").header("alg", "HS256").subject("admin-123").build();
        var admin = new UserPrincipal("admin-123", List.of("ROLE_ADMIN"), "uniprot");
        SecurityContextHolder.getContext().setAuthentication(new UserJwtAuthenticationToken(jwt, admin, authorities));
        MDC.put(CorrelationContext.MDC_KEY, "request-123");

        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(FeignCorrelationAutoConfiguration.class,
                        ServiceTokenAutoConfiguration.class))
                .withPropertyValues("spring.application.name=" + CALLER, "common.service-token.enabled=true",
                        "common.service-token.default-scope=" + SCOPE, "common.jwt.issuer=test-issuer",
                        "common.jwt.secret=test-signing-secret-for-jwt-32bytes")
                .run(context -> {
                    var client = Feign.builder()
                            .requestInterceptors(context.getBeansOfType(RequestInterceptor.class).values())
                            .client((request, options) -> Response.builder().request(request).status(204).build())
                            .target(new HardCodedTarget<>(CatalogApi.class, TARGET, TARGET_URL));

                    try (var response = client.getSavedFilter(42)) {
                        var request = response.request();
                        assertThat(request.url()).isEqualTo(TARGET_URL + INTERNAL_PATH);
                        assertThat(request.headers().get(CorrelationContext.HEADER)).containsExactly("request-123");

                        var authorization = request.headers().get(AUTHORIZATION);
                        assertThat(authorization).hasSize(1);
                        var bearer = authorization.iterator().next();
                        assertThat(bearer).startsWith("Bearer ");
                        var claims = SignedJWT.parse(bearer.substring("Bearer ".length())).getJWTClaimsSet();
                        assertThat(claims.getSubject()).isEqualTo(CALLER);
                        assertThat(claims.getAudience()).containsExactly(TARGET);
                        assertThat(claims.getStringClaim("scope")).isEqualTo(SCOPE);
                        assertThat(claims.getJSONObjectClaim("act")).containsEntry("sub", admin.id());
                    }
                });
    }

    @Test
    void doesNotUseAnAnonymousPrincipalAsTheActor() {
        var cache = mock(ServiceTokenCache.class);
        when(cache.getToken(CALLER, TARGET, SCOPE, null)).thenReturn("service-token");
        SecurityContextHolder.getContext().setAuthentication(new AnonymousAuthenticationToken(
                "test-key", "anonymousUser", AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS")));
        var template = template(TARGET, TARGET_URL, INTERNAL_PATH);

        new ServiceTokenRequestInterceptor(cache, CALLER, SCOPE).apply(template);

        verify(cache).getToken(CALLER, TARGET, SCOPE, null);
        assertThat(template.headers().get(AUTHORIZATION)).containsExactly("Bearer service-token");
    }

    @ParameterizedTest
    @ValueSource(ints = {32, 48, 64})
    void resourceServerAcceptsInterimServiceTokenAtEachHmacKeySize(int secretLength) {
        var secret = "x".repeat(secretLength);
        var issuer = "test-issuer";
        var token = new ServiceTokenMinter(secret, issuer, 300).mint(CALLER, TARGET, SCOPE, "admin-123");

        new ApplicationContextRunner().withConfiguration(AutoConfigurations.of(JwtDecoderConfig.class))
                .withPropertyValues("common.jwt.secret=" + secret, "common.jwt.issuer=" + issuer)
                .run(context -> {
                    var jwt = context.getBean(JwtDecoder.class).decode(token);
                    assertThat(jwt.getAudience()).containsExactly(TARGET);
                    assertThat(jwt.getClaimAsMap("act")).containsEntry("sub", "admin-123");
                });
    }

    @ParameterizedTest
    @CsvSource({
            "gene-service, https://external.example, /internal/v1/saved-filters/42",
            "gene-service, http://localhost:8080, /internal/v1/saved-filters/42",
            "import-service, http://import-service, /internal/v1/saved-filters/42",
            "gene-service, http://gene-service, /api/v1/saved-filters/42"
    })
    void doesNotAttachServiceCredentialsOutsideInternalServiceCalls(String name, String url, String path) {
        var cache = mock(ServiceTokenCache.class);
        var template = template(name, url, path);

        new ServiceTokenRequestInterceptor(cache, CALLER, SCOPE).apply(template);

        assertThat(template.headers()).doesNotContainKey(AUTHORIZATION);
        verifyNoInteractions(cache);
    }

    private static RequestTemplate template(String name, String url, String path) {
        return new RequestTemplate().uri(path).feignTarget(new HardCodedTarget<>(CatalogApi.class, name, url));
    }

    interface CatalogApi {
        @RequestLine("GET /internal/v1/saved-filters/{id}")
        @Headers("Authorization: Bearer user-token")
        Response getSavedFilter(@Param("id") long id);
    }
}
