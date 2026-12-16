package com.bioinformatics.apigateway.filter;

import com.bioinformatics.shared.models.observability.CorrelationId;
import com.bioinformatics.shared.models.security.AppClaims;
import com.bioinformatics.shared.models.security.TypeClaimValue;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.cloud.gateway.route.builder.RouteLocatorBuilder;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.reactive.function.server.RequestPredicates;
import org.springframework.web.reactive.function.server.RouterFunction;
import org.springframework.web.reactive.function.server.RouterFunctions;
import org.springframework.web.reactive.function.server.ServerResponse;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {
        "spring.cloud.config.enabled=false",
        "app.security.public-endpoints[0]=/api/auth/login",
        "app.security.public-endpoints[1]=/api/auth/refresh",
        "app.jwt.secret=" + InboundHeaderSanitizationTests.SIGNING_SECRET,
        "app.jwt.key-bytes-len=32"
})
@Import(InboundHeaderSanitizationTests.TestRoutes.class)
class InboundHeaderSanitizationTests {

    static final String SIGNING_SECRET = "gateway-header-test-key-32-bytes";

    @Autowired
    private ApplicationContext context;

    private WebTestClient client;

    @BeforeEach
    void setUp() {
        client = WebTestClient.bindToApplicationContext(context).build();
    }

    @Test
    void stripsReservedHeadersOnPublicRoute() {
        client.post().uri("/api/auth/login")
                .headers(InboundHeaderSanitizationTests::setClientHeaders)
                .exchange()
                .expectStatus().isOk()
                .expectHeader().doesNotExist("X-User-Id")
                .expectHeader().doesNotExist("X-User-Role")
                .expectHeader().doesNotExist("X-User-Context")
                .expectHeader().doesNotExist("X-Internal-Context")
                .expectHeader().doesNotExist("X-Service-Token")
                .expectHeader().valueEquals("X-Correlation-Id", "request-123")
                .expectHeader().valueEquals("X-Data-Provider", "uniprot");
    }

    @Test
    void retainsOnlyJwtDerivedIdentityOnProtectedRoute() {
        var jwt = validJwt();

        client.get().uri("/api/protected-test")
                .headers(InboundHeaderSanitizationTests::setClientHeaders)
                .headers(headers -> headers.setBearerAuth(jwt))
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals("X-User-Id", "verified-user")
                .expectHeader().valueEquals("X-User-Role", "USER")
                .expectHeader().doesNotExist("X-User-Context")
                .expectHeader().doesNotExist("X-Internal-Context")
                .expectHeader().doesNotExist("X-Service-Token")
                .expectHeader().valueEquals(HttpHeaders.AUTHORIZATION, "Bearer " + jwt)
                .expectHeader().valueEquals("X-Correlation-Id", "request-123")
                .expectHeader().valueEquals("X-Data-Provider", "uniprot");
    }

    @Test
    void forwardsRequestWithoutReservedHeaders() {
        client.post().uri("/api/auth/login")
                .header("X-Correlation-Id", "request-456")
                .exchange()
                .expectStatus().isOk()
                .expectHeader().doesNotExist("X-User-Id")
                .expectHeader().valueEquals("X-Correlation-Id", "request-456");
    }

    @Test
    void forwardsAnonymousRefreshRequest() {
        client.post().uri("/api/auth/refresh?source=test")
                .exchange()
                .expectStatus().isOk();
    }

    @Test
    void generatesOneCorrelationIdAndPropagatesLoggingContextAcrossSchedulerThreads() {
        var authenticatedId = client.get().uri("/api/protected-test")
                .headers(headers -> headers.setBearerAuth(validJwt()))
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals("Test-Log-Service", "api-gateway")
                .expectHeader().valueEquals("Test-Log-User", "verified-user")
                .expectHeader().valueEquals("Test-Log-Actor", "verified-user")
                .expectBody().returnResult().getResponseHeaders().getFirst(CorrelationId.HEADER);

        var headers = client.post().uri("/api/auth/login")
                .header("X-User-Id", "spoofed-user")
                .header(CorrelationId.HEADER, "invalid id")
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals("Test-Log-Service", "api-gateway")
                .expectHeader().doesNotExist("Test-Log-User")
                .expectHeader().doesNotExist("Test-Log-Actor")
                .expectBody().returnResult().getResponseHeaders();

        var forwarded = headers.getFirst("Test-Forwarded-Correlation");
        assertThat(UUID.fromString(authenticatedId)).isNotEqualTo(UUID.fromString(forwarded));
        assertThat(headers.get(CorrelationId.HEADER)).containsExactly(forwarded);
        assertThat(headers.getFirst("Test-Log-Correlation")).isEqualTo(forwarded);
    }

    @Test
    void serviceTokenLogsTheDelegatedActorWithoutChangingForwardedIdentity() {
        var jwt = Jwts.builder().subject("import-service")
                .claim(AppClaims.TYPE.getClaim(), TypeClaimValue.SERVICE_TOKEN.getValue())
                .claim(AppClaims.ACTOR.getClaim(), Map.of("sub", "initiating-admin"))
                .signWith(Keys.hmacShaKeyFor(SIGNING_SECRET.getBytes(StandardCharsets.UTF_8)))
                .compact();

        client.get().uri("/api/protected-test")
                .header(CorrelationId.HEADER, "delegated-request")
                .headers(headers -> headers.setBearerAuth(jwt))
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals("X-User-Id", "import-service")
                .expectHeader().valueEquals("Test-Log-User", "initiating-admin")
                .expectHeader().valueEquals("Test-Log-Actor", "initiating-admin")
                .expectHeader().valueEquals("Test-Forwarded-Correlation", "delegated-request")
                .expectHeader().valueEquals("Test-Log-Correlation", "delegated-request");
    }

    @Test
    void rejectsAuthPathThatExtendsPublicLoginPath() {
        client.post().uri("/api/auth/login/extra")
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void rejectsNestedGenePathContainingAuthLogin() {
        client.post().uri("/api/genes/x/auth/login")
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void rejectsNonPostRequestToPublicPath() {
        client.get().uri("/api/auth/login")
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void rejectsInternalPathWithoutJwt() {
        client.get().uri("/internal/test")
                .exchange()
                .expectStatus().isNotFound();
    }

    @Test
    void rejectsInternalPathBeforeValidatingJwt() {
        client.get().uri("/internal/test")
                .headers(headers -> headers.setBearerAuth(validJwt()))
                .exchange()
                .expectStatus().isNotFound();
    }

    @Test
    void rejectsServiceIdPathWithoutJwt() {
        client.get().uri("/gene-service/internal/test")
                .exchange()
                .expectStatus().isNotFound();
    }

    @Test
    void rejectsBareServiceIdPath() {
        client.get().uri("/gene-service")
                .exchange()
                .expectStatus().isNotFound();
    }

    @Test
    void rejectsServiceIdPathBeforeValidatingJwt() {
        client.get().uri("/gene-service/internal/test")
                .headers(headers -> headers.setBearerAuth(validJwt()))
                .exchange()
                .expectStatus().isNotFound();
    }

    @Test
    void rejectsPrivatePathPreflight() {
        client.options().uri("/internal/test")
                .header(HttpHeaders.ORIGIN, "https://example.com")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET")
                .exchange()
                .expectStatus().isNotFound()
                .expectHeader().value(CorrelationId.HEADER, value ->
                        assertThat(UUID.fromString(value).toString()).isEqualTo(value));
    }

    @Test
    void doesNotApplyPrivateDenialToApiPreflight() {
        client.options().uri("/api/protected-test")
                .header(HttpHeaders.ORIGIN, "https://example.com")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET")
                .exchange()
                .expectStatus().isForbidden();
    }

    @Test
    void doesNotBlockManagementNamespace() {
        client.get().uri("/actuator/test/health")
                .headers(headers -> headers.setBearerAuth(validJwt()))
                .exchange()
                .expectStatus().isOk();
    }

    private static String validJwt() {
        return Jwts.builder().subject("verified-user")
                .claim(AppClaims.ROLES.getClaim(), List.of("USER"))
                .signWith(Keys.hmacShaKeyFor(SIGNING_SECRET.getBytes(StandardCharsets.UTF_8)))
                .compact();
    }

    private static void setClientHeaders(HttpHeaders headers) {
        headers.add("x-uSeR-id", "client-id-1");
        headers.add("X-User-Id", "client-id-2");
        headers.add("X-User-Role", "client-role");
        headers.add("X-USER-Context", "client-context");
        headers.add("x-INTERNAL-Context", "client-context");
        headers.add("x-Service-Token", "client-token");
        headers.add("X-Correlation-Id", "request-123");
        headers.add("X-Data-Provider", "uniprot");
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class TestRoutes {

        @Bean
        RouteLocator headerTestRoutes(RouteLocatorBuilder builder) {
            return builder.routes()
                    .route("auth-header-test", route -> route.path("/api/auth/**").uri("forward:/test/headers"))
                    .route("gene-header-test", route -> route.path("/api/genes/**").uri("forward:/test/headers"))
                    .route("internal-deny-test", route -> route.path("/internal/**").uri("forward:/test/headers"))
                    .route("service-id-deny-test", route -> route.path("/gene-service/**").uri("forward:/test/headers"))
                    .route("management-test", route -> route.path("/actuator/test/**").uri("forward:/test/headers"))
                    .route("protected-header-test", route -> route.path("/api/protected-test").uri("forward:/test/headers"))
                    .build();
        }

        @Bean
        RouterFunction<ServerResponse> echoRoutedHeaders() {
            return RouterFunctions.route(RequestPredicates.path("/test/headers"), request ->
                    Mono.defer(() -> ServerResponse.ok()
                            .headers(headers -> {
                                headers.addAll(request.headers().asHttpHeaders());
                                headers.add("Test-Forwarded-Correlation", request.headers().firstHeader(CorrelationId.HEADER));
                                addLogHeader(headers, "Test-Log-Correlation", CorrelationId.MDC_KEY);
                                addLogHeader(headers, "Test-Log-Service", "serviceId");
                                addLogHeader(headers, "Test-Log-User", "userId");
                                addLogHeader(headers, "Test-Log-Actor", "actor");
                            })
                            .build()).subscribeOn(Schedulers.single()));
        }

        private static void addLogHeader(HttpHeaders headers, String name, String mdcKey) {
            var value = MDC.get(mdcKey);
            if (value != null) {
                headers.add(name, value);
            }
        }
    }
}