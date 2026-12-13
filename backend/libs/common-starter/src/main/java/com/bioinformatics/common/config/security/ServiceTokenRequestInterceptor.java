package com.bioinformatics.common.config.security;

import feign.RequestInterceptor;
import feign.RequestTemplate;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.context.SecurityContextHolder;

import java.net.URI;

/**
 * Feign {@link RequestInterceptor} that attaches a service-to-service JWT to
 * outgoing Feign requests.
 *
 * <p>The token is minted locally (interim HMAC mechanism, risk R8) and cached
 * until shortly before expiry. The interceptor:
 * <ol>
 *   <li>Extracts the target service from the request URL host
 *   <li>Resolves the calling service ID from {@code spring.application.name}
 *   <li>Extracts the current user's subject from the {@code SecurityContext}
 *       (for the RFC 8693 {@code act} claim)
 *   <li>Retrieves or mints a cached service token
 *   <li>Sets the {@code Authorization: Bearer <token>} header
 * </ol>
 *
 * <p>Only active when {@code common.service-token.enabled=true}.
 */
@Slf4j
public class ServiceTokenRequestInterceptor implements RequestInterceptor {

    private final ServiceTokenCache tokenCache;
    private final String callingServiceId;
    private final String defaultScope;

    /**
     * @param tokenCache       cached token provider
     * @param callingServiceId the calling service ID (from {@code spring.application.name})
     * @param defaultScope     default scope string for minted tokens
     */
    public ServiceTokenRequestInterceptor(final ServiceTokenCache tokenCache,
                                          final String callingServiceId,
                                          final String defaultScope) {
        this.tokenCache = tokenCache;
        this.callingServiceId = callingServiceId;
        this.defaultScope = defaultScope;
    }

    @Override
    public void apply(final RequestTemplate template) {
        var targetService = extractTargetService(template);
        if (targetService == null || targetService.equals(callingServiceId)) {
            // Same-service or non-service call — skip token attachment
            return;
        }

        var actorSub = extractCurrentSubject();
        var token = tokenCache.getToken(callingServiceId, targetService, defaultScope, actorSub);
        template.header("Authorization", "Bearer " + token);
        log.debug("Attached service token to Feign request: target='{}', actorSub='{}'", targetService, actorSub);
    }

    /**
     * Extracts the target service ID from the request URL.
     *
     * <p>For Spring Cloud LoadBalancer URLs like {@code http://gene-service/internal/v1/...},
     * the host is the service ID. For direct URLs (e.g. in tests), the host may be
     * {@code localhost} or an IP — in that case, no token is attached.
     */
    private String extractTargetService(final RequestTemplate template) {
        var url = template.url();
        if (url.isBlank()) {
            return null;
        }
        try {
            var host = URI.create(url).getHost();
            if (host == null || host.isBlank()) {
                return null;
            }
            // Skip localhost / IP addresses (test or direct connections)
            if (host.equals("localhost") || host.equals("127.0.0.1") || host.matches("\\d+\\.\\d+\\.\\d+\\.\\d+")) {
                return null;
            }
            return host;
        } catch (IllegalArgumentException _) {
            return null;
        }
    }

    /**
     * Extracts the current authenticated user's subject from the SecurityContext,
     * if available. Used as the RFC 8693 actor claim.
     */
    private String extractCurrentSubject() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated()) {
            return null;
        }
        var principal = auth.getPrincipal();
        if (principal instanceof String name && !name.isBlank()) {
            return name;
        }
        if (principal instanceof UserJwtAuthenticationToken userToken && userToken.getPrincipal() != null) {
            return userToken.getPrincipal().id();
        }
        return null;
    }
}
