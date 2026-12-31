package com.bioinformatics.apigateway.config;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.cloud.gateway.route.builder.RouteLocatorBuilder;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.concurrent.TimeoutException;

/**
 * Checks what a client gets when a circuit breaker forwards to {@code /fallback/<service>}.
 */
@SpringBootTest(properties = {
        "spring.cloud.config.enabled=false",
        "app.security.public-endpoints[0]=/api/down",
        "app.security.public-endpoints[1]=/api/unregistered",
        "app.security.public-endpoints[2]=/api/slow"
})
@Import(FallbackConfigTest.TestRoutes.class)
class FallbackConfigTest {

    @Autowired
    private ApplicationContext context;

    private WebTestClient client;

    @BeforeEach
    void setUp() {
        client = WebTestClient.bindToApplicationContext(context).build();
    }

    @Test
    void refusedConnectionIs503() {
        expectError("/api/down", HttpStatus.SERVICE_UNAVAILABLE,
                "The gene service is currently unavailable. Please try again later.");
    }

    @Test
    void serviceWithoutInstancesIs503() {
        expectError("/api/unregistered", HttpStatus.SERVICE_UNAVAILABLE,
                "The import service is currently unavailable. Please try again later.");
    }

    @Test
    void timeoutIs504() {
        expectError("/api/slow", HttpStatus.GATEWAY_TIMEOUT,
                "The export service took too long to answer. Please try again later.");
    }

    @Test
    void clientsCannotCallTheFallbackPath() {
        client.get().uri("/fallback/gene").exchange()
                .expectStatus().isNotFound()
                .expectBody().isEmpty();
    }

    private void expectError(String path, HttpStatus status, String message) {
        client.post().uri(path).bodyValue(Map.of("accession", "P12345")).exchange()
                .expectStatus().isEqualTo(status)
                .expectHeader().exists("X-Correlation-Id")
                .expectBody()
                .jsonPath("$.status").isEqualTo(status.value())
                .jsonPath("$.error").isEqualTo(status.getReasonPhrase())
                .jsonPath("$.message").isEqualTo(message)
                .jsonPath("$.timestamp").isNotEmpty()
                .jsonPath("$.length()").isEqualTo(4);
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class TestRoutes {

        @Bean
        RouteLocator fallbackTestRoutes(RouteLocatorBuilder builder) {
            return builder.routes()
                    // Nothing listens on port 1
                    .route("down", route -> route.path("/api/down")
                            .filters(filters -> filters.circuitBreaker(config -> config
                                    .setName("down").setFallbackUri("forward:/fallback/gene")))
                            .uri("http://127.0.0.1:1"))
                    .route("unregistered", route -> route.path("/api/unregistered")
                            .filters(filters -> filters.circuitBreaker(config -> config
                                    .setName("unregistered").setFallbackUri("forward:/fallback/import")))
                            .uri("lb://import-service"))
                    .route("slow", route -> route.path("/api/slow")
                            .filters(filters -> filters
                                    .circuitBreaker(config -> config
                                            .setName("slow").setFallbackUri("forward:/fallback/export"))
                                    .filter((_, _) -> Mono.error(new TimeoutException("test"))))
                            .uri("http://127.0.0.1:1"))
                    .build();
        }
    }
}
