package com.bioinformatics.apigateway.filter;


import com.bioinformatics.apigateway.config.ApplicationProperties;
import com.bioinformatics.shared.models.security.AppClaims;
import com.bioinformatics.shared.models.security.TypeClaimValue;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.NonNull;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static com.bioinformatics.shared.models.security.AppHeaders.USER_ID;
import static com.bioinformatics.shared.models.security.AppHeaders.USER_ROLE;
import static com.bioinformatics.shared.models.security.Constants.BEARER;

@Component
@Slf4j
@RequiredArgsConstructor
public class JwtGatewayFilter implements GlobalFilter, Ordered {

    private final ApplicationProperties properties;

    @Override
    public @NonNull Mono<Void> filter(ServerWebExchange exchange, @NonNull GatewayFilterChain chain) {
        var request = exchange.getRequest();
        log.debug("Incoming request: {} {}", request.getMethod().name(), request.getURI().getPath());
        if (shouldNotFilter(request)) {
            log.debug("Skipping JWT filter for public endpoint: {}", request.getURI().getPath());
            return chain.filter(exchange);
        }

        var authHeader = exchange.getRequest().getHeaders().getFirst(HttpHeaders.AUTHORIZATION);
        if (authHeader == null || !authHeader.startsWith(BEARER)) {
            log.error("Unauthorized access : No access token presents");
            return unauthorized(exchange);
        }

        var token = authHeader.substring(BEARER.length());
        try {
            var claims = Jwts.parser()
                    .verifyWith(getSigningKey())
                    .clockSkewSeconds(60)
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();

            if (claims.getExpiration() != null
                    && claims.getExpiration().before(new Date())) {
                return unauthorized(exchange);
            }

            var userId = claims.getSubject();
            var role = getRoleClaim(claims.get(AppClaims.ROLES.getClaim()));
            var mutated = exchange.getRequest().mutate()
                    .header(USER_ID.getHeader(), Objects.requireNonNullElse(userId, USER_ID.getDefaultValue()))
                    .header(USER_ROLE.getHeader(), role.toArray(String[]::new))
                    .build();

            var serviceToken = TypeClaimValue.SERVICE_TOKEN.getValue().equals(claims.get(AppClaims.TYPE.getClaim()));
            var logUser = serviceToken ? actorSubject(claims) : userId;
            var logActor = logUser != null ? logUser : userId;
            var authenticatedExchange = exchange.mutate().request(mutated).build();
            return Mono.defer(() -> {
                log.debug("JWT validated for subject='{}' roles={} path={}", userId, role, request.getURI().getPath());
                return chain.filter(authenticatedExchange);
            }).contextWrite(context -> GatewayLogContext.withIdentity(context, logUser, logActor));

        } catch (JwtException | IllegalArgumentException e) {
            log.error("JWT invalid: {}", e.getMessage());
            return unauthorized(exchange);
        }
    }

    private static String actorSubject(Claims claims) {
        return claims.get(AppClaims.ACTOR.getClaim()) instanceof Map<?, ?> actor
                && actor.get("sub") instanceof String subject && !subject.isBlank() ? subject : null;
    }

    private boolean shouldNotFilter(final ServerHttpRequest request) {
        var path = request.getURI().getPath();
        return HttpMethod.POST.matches(request.getMethod().name())
                && properties.security().publicEndpoints().stream().anyMatch(path::equals);
    }

    private SecretKey getSigningKey() {
        var hs256KeyBytes = properties.jwt().keyBytesLen();
        byte[] keyBytes = properties.jwt().secret().getBytes(StandardCharsets.UTF_8);
        if (keyBytes.length < hs256KeyBytes) {
            byte[] padded = new byte[hs256KeyBytes];
            System.arraycopy(keyBytes, 0, padded, 0, keyBytes.length);
            keyBytes = padded;
        }
        return Keys.hmacShaKeyFor(keyBytes);
    }

    private List<String> getRoleClaim(Object role) {
        if (role instanceof List<?> roles) {
            return roles.stream().map(Object::toString).toList();
        }
        return List.of(USER_ROLE.getDefaultValue());
    }

    private Mono<Void> unauthorized(ServerWebExchange exchange) {
        exchange.getResponse().setStatusCode(HttpStatus.UNAUTHORIZED);
        exchange.getResponse().getHeaders().add(HttpHeaders.WWW_AUTHENTICATE,
                BEARER.concat("error=\"invalid_token\""));
        return exchange.getResponse().setComplete();
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE + 100;
    }

}
