package com.bioinformatics.common.config.security;

import com.bioinformatics.shared.models.security.UserPrincipal;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

import static com.bioinformatics.common.config.security.JwtClaimUtils.roles;
import static com.bioinformatics.shared.models.security.AppClaims.DATA_PROVIDER;
import static com.bioinformatics.shared.models.security.Constants.ROLE_PREFIX;

/**
 * Converts a JWT's {@code roles} claim into Spring Security {@link GrantedAuthority} objects.
 *
 * <p>This is used when a service validates JWTs directly through a {@code JwtDecoder}, allowing
 * standard {@code @PreAuthorize("hasRole('ADMIN')") } checks without custom parsing logic.
 */
public class CustomJwtAuthenticationConverter implements Converter<Jwt, AbstractAuthenticationToken> {

    /**
     * Constructs a JWT authentication converter configured with this custom role extractor.
     *
     * @return a ready-to-use JWT authentication converter
     */
    public static CustomJwtAuthenticationConverter jwtAuthenticationConverter() {
        return new CustomJwtAuthenticationConverter();
    }

    /**
     * Extracts the role claims from the JWT and turns them into {@link GrantedAuthority} objects.
     *
     * @param jwt validated JWT payload
     * @return collection of granted authorities, or empty collection if no roles are present
     */
    @Override
    public AbstractAuthenticationToken convert(Jwt jwt) {
        var roleNames = roles(jwt);
        var authorities = roleNames.stream()
                .map(role -> role.startsWith(ROLE_PREFIX) ? role : ROLE_PREFIX + role)
                .map(SimpleGrantedAuthority::new)
                .toList();
        var principal = new UserPrincipal(jwt.getSubject(), roleNames, jwt.getClaimAsString(DATA_PROVIDER.getClaim()));
        return new UserJwtAuthenticationToken(jwt, principal, authorities);
    }
}