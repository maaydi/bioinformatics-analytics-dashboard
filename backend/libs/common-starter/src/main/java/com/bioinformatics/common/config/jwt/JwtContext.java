package com.bioinformatics.common.config.jwt;

import com.bioinformatics.common.config.security.JwtClaimUtils;
import com.bioinformatics.common.config.security.UserJwtAuthenticationToken;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static com.bioinformatics.shared.models.security.AppClaims.USER_ID;
import static com.bioinformatics.shared.models.security.Constants.ADMIN_ROLE;
import static com.bioinformatics.shared.models.security.Constants.ROLE_PREFIX;

/**
 * Convenience access helper for extracting the authenticated JWT subject and claims from the
 * current Spring Security context.
 *
 * <p>This keeps controllers and services from reaching into security internals while still enabling
 * straightforward checks for the current user identity, roles, and admin status.
 */
@Component
public class JwtContext {

    private Optional<Jwt> currentJwt() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated()) {
            return Optional.empty();
        }
        if (auth instanceof UserJwtAuthenticationToken userJwtAuthenticationToken) {
            return Optional.of(userJwtAuthenticationToken.getToken());
        }
        return auth instanceof JwtAuthenticationToken jwtAuthenticationToken
                ? Optional.of(jwtAuthenticationToken.getToken())
                : Optional.empty();
    }

    public Optional<String> getCurrentUsername() {
        return currentJwt().map(Jwt::getSubject);
    }

    public Optional<String> getCurrentUserId() {
        return currentJwt().map(jwt -> jwt.getClaimAsString(USER_ID.getClaim()));
    }

    public List<String> getCurrentUserRoles() {
        return currentJwt()
                .map(JwtClaimUtils::roles)
                .orElse(Collections.emptyList());
    }

    public boolean hasRole(String role) {
        var roles = getCurrentUserRoles();
        var target = role.startsWith(ROLE_PREFIX) ? role : ROLE_PREFIX + role;
        return roles.contains(target);
    }

    public boolean isAdmin() {
        return hasRole(ADMIN_ROLE);
    }
}