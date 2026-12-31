package com.bioinformatics.apigateway.config;

import com.bioinformatics.apigateway.dto.ErrorResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.reactive.function.server.RouterFunction;
import org.springframework.web.reactive.function.server.RouterFunctions;
import org.springframework.web.reactive.function.server.ServerRequest;
import org.springframework.web.reactive.function.server.ServerResponse;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.concurrent.TimeoutException;

import static org.springframework.cloud.gateway.support.ServerWebExchangeUtils.CIRCUITBREAKER_EXECUTION_EXCEPTION_ATTR;

/**
 * Answers for a service that is unavailable or too slow. The circuit breakers in {@code api-gateway.yml} forward to
 * {@code /fallback/<service>}.
 */
@Configuration(proxyBeanMethods = false)
@Slf4j
public class FallbackConfig {

    private static final String PATH_PREFIX = "/fallback/";

    @Bean
    RouterFunction<ServerResponse> fallbackRoute() {
        return RouterFunctions.route(FallbackConfig::isForwardedByCircuitBreaker, FallbackConfig::unavailable);
    }

    /**
     * Only a circuit breaker sets the attribute, so a client that calls the path gets a {@code 404} like for any other
     * private path.
     */
    private static boolean isForwardedByCircuitBreaker(ServerRequest request) {
        return request.path().startsWith(PATH_PREFIX)
                && request.attribute(CIRCUITBREAKER_EXECUTION_EXCEPTION_ATTR).isPresent();
    }

    private static Mono<ServerResponse> unavailable(ServerRequest request) {
        var service = request.path().substring(PATH_PREFIX.length());
        var cause = request.attribute(CIRCUITBREAKER_EXECUTION_EXCEPTION_ATTR).orElseThrow();
        log.warn("No answer from the {} service: {}", service, cause.toString());

        var timeout = isTimeout(cause);
        var status = timeout ? HttpStatus.GATEWAY_TIMEOUT : HttpStatus.SERVICE_UNAVAILABLE;
        var message = "The " + service + " service "
                + (timeout ? "took too long to answer" : "is currently unavailable") + ". Please try again later.";
        return ServerResponse.status(status)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(ErrorResponse.builder()
                        .status(status.value())
                        .error(status.getReasonPhrase())
                        .message(message)
                        .timestamp(Instant.now())
                        .build());
    }

    /**
     * The time limit of the circuit breaker gives the first exception, the one of the HTTP client the second.
     */
    private static boolean isTimeout(Object cause) {
        return cause instanceof TimeoutException
                || cause instanceof ResponseStatusException e && e.getStatusCode() == HttpStatus.GATEWAY_TIMEOUT;
    }
}
