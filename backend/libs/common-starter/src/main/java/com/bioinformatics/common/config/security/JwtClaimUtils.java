package com.bioinformatics.common.config.security;

import org.springframework.security.oauth2.jwt.Jwt;

import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

import static com.bioinformatics.shared.models.security.AppClaims.ROLES;

/**
 * Utility helpers for extracting and normalizing claims from a {@link Jwt}.
 *
 * <p>Centralizing claim parsing here keeps role and identity extraction consistent across the
 * common starter, avoiding duplicated and divergent parsing logic in individual services.
 */
public final class JwtClaimUtils {

    private JwtClaimUtils() {
    }

    /**
     * Extracts the list of roles carried by the JWT.
     *
     * <p>Supports both a JSON array claim and a comma-separated string claim, normalizing each
     * entry by trimming whitespace and dropping blank values.
     *
     * @param jwt validated JWT payload
     * @return immutable list of role names, or an empty list when no roles are present
     */
    public static List<String> roles(Jwt jwt) {
        var claim = jwt.getClaims().get(ROLES.getClaim());
        if (claim instanceof Collection<?> values) {
            return values.stream()
                    .filter(Objects::nonNull)
                    .map(Object::toString)
                    .map(String::trim)
                    .filter(role -> !role.isEmpty())
                    .toList();
        }
        if (claim instanceof String value && !value.isBlank()) {
            return Stream.of(value.split(","))
                    .map(String::trim)
                    .filter(role -> !role.isEmpty())
                    .toList();
        }
        return List.of();
    }
}