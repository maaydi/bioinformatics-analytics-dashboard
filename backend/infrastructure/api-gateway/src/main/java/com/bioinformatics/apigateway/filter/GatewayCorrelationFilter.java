package com.bioinformatics.apigateway.filter;

import com.bioinformatics.shared.models.observability.CorrelationId;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
@Slf4j
public class GatewayCorrelationFilter implements WebFilter {
    private final String serviceId;

    public GatewayCorrelationFilter(@Value("${spring.application.name:api-gateway}") String serviceId) {
        this.serviceId = serviceId;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        var inbound = exchange.getRequest().getHeaders().getFirst(CorrelationId.HEADER);
        var correlationId = CorrelationId.isValid(inbound) ? inbound : CorrelationId.generate();
        var request = exchange.getRequest().mutate().header(CorrelationId.HEADER, correlationId).build();
        var correlatedExchange = exchange.mutate().request(request).build();
        var response = exchange.getResponse();
        response.beforeCommit(() -> Mono.fromRunnable(() -> response.getHeaders().set(CorrelationId.HEADER, correlationId)));

        return Mono.defer(() -> {
            if (inbound != null && !correlationId.equals(inbound)) {
                log.warn("Replacing invalid correlation ID (length={})", inbound.length());
            }
            return chain.filter(correlatedExchange);
        }).contextWrite(context -> GatewayLogContext.withIngress(context, correlationId, serviceId));
    }
}
