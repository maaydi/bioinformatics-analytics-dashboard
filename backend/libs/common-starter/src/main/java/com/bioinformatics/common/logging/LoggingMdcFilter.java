package com.bioinformatics.common.logging;

import com.bioinformatics.common.config.security.ServiceTokenAuthenticationToken;
import com.bioinformatics.shared.models.security.UserPrincipal;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.jspecify.annotations.NonNull;
import org.slf4j.MDC;
import org.springframework.core.annotation.Order;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Populates MDC keys ({@code serviceId}, {@code userId}, {@code actor}) for structured logging.
 * Runs after the Spring Security filter chain so the {@code SecurityContextHolder} is already populated.
 */
@Order(0)
public class LoggingMdcFilter extends OncePerRequestFilter {

    public static final String MDC_SERVICE_ID = "serviceId";
    public static final String MDC_USER_ID = "userId";
    public static final String MDC_ACTOR = "actor";

    private final String serviceId;

    public LoggingMdcFilter(String serviceId) {
        this.serviceId = serviceId;
    }

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request, @NonNull HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        MDC.put(MDC_SERVICE_ID, serviceId);
        try {
            populateUserMdc();
            chain.doFilter(request, response);
        } finally {
            MDC.remove(MDC_SERVICE_ID);
            MDC.remove(MDC_USER_ID);
            MDC.remove(MDC_ACTOR);
        }
    }

    private void populateUserMdc() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()
                || authentication instanceof AnonymousAuthenticationToken) {
            return;
        }
        if (authentication instanceof ServiceTokenAuthenticationToken service) {
            var actor = service.getActorSub();
            if (StringUtils.hasText(actor)) {
                MDC.put(MDC_USER_ID, actor);
                MDC.put(MDC_ACTOR, actor);
            } else {
                MDC.put(MDC_ACTOR, service.getName());
            }
        } else if (authentication.getPrincipal() instanceof UserPrincipal user) {
            MDC.put(MDC_USER_ID, user.id());
            MDC.put(MDC_ACTOR, user.id());
        } else {
            MDC.put(MDC_USER_ID, authentication.getName());
            MDC.put(MDC_ACTOR, authentication.getName());
        }
    }
}

