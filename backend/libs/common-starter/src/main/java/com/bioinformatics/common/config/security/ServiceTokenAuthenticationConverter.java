package com.bioinformatics.common.config.security;

import com.bioinformatics.shared.models.security.AppClaims;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.List;
import java.util.Map;

/**
 * Converts a service-type JWT ({@code type=service}) into a {@link ServiceTokenAuthenticationToken}.
 *
 * <p>Extracts the scope claim (space-delimited string) and maps each scope to a
 * {@code SCOPE_}-prefixed {@link GrantedAuthority}. This is the counterpart to
 * {@link CustomJwtAuthenticationConverter} which handles user access tokens.
 *
 * <p>The {@code SCOPE_} prefix distinguishes service-token authorities from user-token
 * {@code ROLE_} authorities, enabling security chains to enforce scope-based access
 * on {@code /internal/**} endpoints while rejecting user tokens.
 */
public class ServiceTokenAuthenticationConverter implements Converter<Jwt, AbstractAuthenticationToken> {

    private static final String SCOPE_PREFIX = "SCOPE_";

    /**
     * Extracts scopes from the JWT and builds a {@link ServiceTokenAuthenticationToken}.
     *
     * @param jwt validated service-type JWT
     * @return authenticated token with {@code SCOPE_} authorities
     */
    @Override
    public AbstractAuthenticationToken convert(Jwt jwt) {
        var scopes = parseScopes(jwt);
        var authorities = scopes.stream()
                .map(scope -> scope.startsWith(SCOPE_PREFIX) ? scope : SCOPE_PREFIX + scope)
                .map(SimpleGrantedAuthority::new)
                .toList();
        var actorSub = extractActorSub(jwt);
        return new ServiceTokenAuthenticationToken(jwt, jwt.getSubject(), scopes, actorSub, authorities);
    }

    /**
     * Parses the space-delimited {@code scope} claim into a list of individual scopes.
     *
     * @param jwt the JWT
     * @return immutable list of scope strings, or empty list when absent
     */
    private static List<String> parseScopes(Jwt jwt) {
        var scopeClaim = jwt.getClaimAsString(AppClaims.SCOPE.getClaim());
        if (scopeClaim == null || scopeClaim.isBlank()) {
            return List.of();
        }
        return List.of(scopeClaim.trim().split("\\s+"));
    }

    /**
     * Extracts the RFC 8693 actor subject from the {@code act} claim.
     *
     * @param jwt the JWT
     * @return the actor subject, or {@code null} when the claim is absent
     */
    private static String extractActorSub(Jwt jwt) {
        var act = jwt.getClaim(AppClaims.ACTOR.getClaim());
        if (act instanceof Map<?, ?> map) {
            var sub = map.get("sub");
            return sub != null ? sub.toString() : null;
        }
        return null;
    }
}

