package com.bioinformatics.apigateway.filter;

import org.jspecify.annotations.NonNull;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.util.Locale;

@Component
public class InboundHeaderSanitizationFilter implements GlobalFilter, Ordered {

    @Override
    public @NonNull Mono<Void> filter(ServerWebExchange exchange, @NonNull GatewayFilterChain chain) {
        var request = exchange.getRequest();
        var reservedHeaders = request.getHeaders().headerNames().stream()
                .filter(InboundHeaderSanitizationFilter::isReservedHeader)
                .toList();
        if (reservedHeaders.isEmpty()) {
            return chain.filter(exchange);
        }

        var sanitized = request.mutate()
                .headers(headers -> reservedHeaders.forEach(headers::remove))
                .build();
        return chain.filter(exchange.mutate().request(sanitized).build());
    }

    private static boolean isReservedHeader(String name) {
        var normalized = name.toLowerCase(Locale.ROOT);
        return normalized.startsWith("x-user-")
                || normalized.startsWith("x-internal-")
                || normalized.startsWith("x-service-");
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE;
    }
}