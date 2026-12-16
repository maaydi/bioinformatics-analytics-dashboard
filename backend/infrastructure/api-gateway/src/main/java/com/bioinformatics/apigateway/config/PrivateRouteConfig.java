package com.bioinformatics.apigateway.config;

import org.jspecify.annotations.NonNull;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.cloud.gateway.route.Route;
import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.net.URI;

@Configuration(proxyBeanMethods = false)
public class PrivateRouteConfig {

    @Bean
    RouteLocator privateRouteLocator() {
        var privateRoute = Route.async()
                .id("private-path-deny")
                .uri(URI.create("no://op"))
                .predicate(exchange -> isPrivatePath(exchange.getRequest().getURI().getPath()))
                .order(Ordered.HIGHEST_PRECEDENCE)
                .build();
        return () -> Flux.just(privateRoute);
    }

    @Bean
    GlobalFilter privatePathFilter() {
        return new PrivatePathFilter();
    }

    @Bean
    WebFilter privatePreflightFilter() {
        return new PrivatePreflightFilter();
    }

    private static boolean isPrivatePath(String path) {
        if (path.equals("/internal") || path.startsWith("/internal/")) {
            return true;
        }
        if (!path.startsWith("/") || path.equals("/")) {
            return false;
        }

        var segmentEnd = path.indexOf('/', 1);
        var firstSegment = segmentEnd < 0 ? path.substring(1) : path.substring(1, segmentEnd);
        return !firstSegment.equals("api")
                && !firstSegment.equals("actuator");
    }

    private static Mono<Void> notFound(ServerWebExchange exchange) {
        exchange.getResponse().setStatusCode(HttpStatus.NOT_FOUND);
        return exchange.getResponse().setComplete();
    }

    private static final class PrivatePathFilter implements GlobalFilter, Ordered {

        @Override
        public @NonNull Mono<Void> filter(ServerWebExchange exchange, @NonNull GatewayFilterChain chain) {
            if (isPrivatePath(exchange.getRequest().getURI().getPath())) {
                return notFound(exchange);
            }
            return chain.filter(exchange);
        }

        @Override
        public int getOrder() {
            return Ordered.HIGHEST_PRECEDENCE;
        }
    }

    private static final class PrivatePreflightFilter implements WebFilter, Ordered {

        @Override
        public @NonNull Mono<Void> filter(ServerWebExchange exchange, @NonNull WebFilterChain chain) {
            var request = exchange.getRequest();
            var isPreflight = request.getMethod() == HttpMethod.OPTIONS
                    && request.getHeaders().getFirst(HttpHeaders.ORIGIN) != null
                    && request.getHeaders().getFirst(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD) != null;
            if (isPreflight && isPrivatePath(request.getURI().getPath())) {
                return notFound(exchange);
            }
            return chain.filter(exchange);
        }

        @Override
        public int getOrder() {
            return Ordered.HIGHEST_PRECEDENCE + 1;
        }
    }
}