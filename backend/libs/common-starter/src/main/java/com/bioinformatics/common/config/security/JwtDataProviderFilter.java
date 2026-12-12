package com.bioinformatics.common.config.security;

import com.bioinformatics.shared.models.security.UserPrincipal;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.NonNull;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Objects;

import static com.bioinformatics.shared.models.security.AppHeaders.DATA_PROVIDER;

/**
 * Enriches the authenticated principal with the request's data-provider context.
 *
 * <p>When a request carries a {@code data-provider} header that differs from the value embedded in
 * the JWT, this filter replaces the principal with an enriched one so downstream code sees a single,
 * consistent source of truth for the active data provider.
 */
public final class JwtDataProviderFilter extends OncePerRequestFilter {

    /**
     * Replaces the current authentication with an enriched principal when the data-provider header
     * overrides the JWT-embedded value.
     *
     * @param request   current servlet request
     * @param response  current servlet response
     * @param filterChain next filter in the chain
     * @throws ServletException if the request cannot be processed
     * @throws IOException if the downstream chain fails
     */
    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request, @NonNull HttpServletResponse response,
                                    @NonNull FilterChain filterChain) throws ServletException, IOException {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication instanceof UserJwtAuthenticationToken userAuthentication) {
            var principal = userAuthentication.getPrincipal();
            var dataProvider = request.getHeader(DATA_PROVIDER.getHeader());
            if (dataProvider == null) {
                dataProvider = principal.dataProvider();
            }
            if (!Objects.equals(dataProvider, principal.dataProvider())) {
                var enrichedPrincipal = new UserPrincipal(principal.id(), principal.roles(), dataProvider);
                var enrichedAuthentication = new UserJwtAuthenticationToken(
                        userAuthentication.getToken(), enrichedPrincipal, userAuthentication.getAuthorities());
                enrichedAuthentication.setDetails(userAuthentication.getDetails());
                SecurityContextHolder.getContext().setAuthentication(enrichedAuthentication);
            }
        }
        filterChain.doFilter(request, response);
    }
}