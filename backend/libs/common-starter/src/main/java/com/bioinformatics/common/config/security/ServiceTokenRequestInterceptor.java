package com.bioinformatics.common.config.security;

import com.bioinformatics.shared.models.security.UserPrincipal;
import feign.RequestInterceptor;
import feign.RequestTemplate;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.util.Assert;

import java.net.URI;
import java.util.function.Supplier;

/**
 * Feign {@link RequestInterceptor} that attaches a service-to-service JWT to internal calls
 * addressed by discovery service ID. Tokens are minted locally (interim mechanism, risk R8)
 * and cached until shortly before expiry.
 *
 * <p>The RFC 8693 actor is the authenticated user or an explicit actor bound for a
 * background call.
 *
 * <p>Only active when {@code common.service-token.enabled=true}.
 */
@Slf4j
public class ServiceTokenRequestInterceptor implements RequestInterceptor {

    private static final String AUTHORIZATION = "Authorization";
    private static final ScopedValue<String> ACTOR_SUBJECT = ScopedValue.newInstance();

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

    /**
     * Binds an actor for a synchronous background call. The subject must come from trusted
     * server-side state, such as the authenticated initiator persisted with a batch job.
     */
    public static <T> T withActor(final String subject, final Supplier<T> action) {
        Assert.hasText(subject, "Service token actor subject must not be blank");
        return ScopedValue.where(ACTOR_SUBJECT, subject).call(action::get);
    }

    @Override
    public void apply(final RequestTemplate template) {
        var targetService = extractTargetService(template);
        if (targetService == null || targetService.equalsIgnoreCase(callingServiceId)) {
            return;
        }

        var actorSub = ACTOR_SUBJECT.isBound() ? ACTOR_SUBJECT.get() : extractCurrentSubject();
        var token = tokenCache.getToken(callingServiceId, targetService, defaultScope, actorSub);
        template.removeHeader(AUTHORIZATION);
        template.header(AUTHORIZATION, "Bearer " + token);
        log.debug("Attached service token to Feign request: target='{}', actorSub='{}'", targetService, actorSub);
    }

    private static String extractTargetService(final RequestTemplate template) {
        // Feign runs interceptors before applying the target URL to the relative request path.
        var target = template.feignTarget();
        if (target == null || !template.path().startsWith("/internal/")) {
            return null;
        }

        var targetUrl = URI.create(target.url());
        var host = targetUrl.getHost();
        if (host == null || !host.equalsIgnoreCase(target.name()) || targetUrl.getPort() != -1
                || host.equalsIgnoreCase("localhost") || host.matches("\\d+(\\.\\d+){3}") || host.startsWith("[")) {
            return null;
        }
        return target.name();
    }

    /**
     * Extracts the current authenticated user's subject from the SecurityContext,
     * if available. Used as the RFC 8693 actor claim.
     */
    private static String extractCurrentSubject() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || auth instanceof AnonymousAuthenticationToken
                || auth instanceof ServiceTokenAuthenticationToken) {
            return null;
        }
        return switch (auth.getPrincipal()) {
            case UserPrincipal user -> user.id();
            case String name when !name.isBlank() -> name;
            case null, default -> null;
        };
    }
}
