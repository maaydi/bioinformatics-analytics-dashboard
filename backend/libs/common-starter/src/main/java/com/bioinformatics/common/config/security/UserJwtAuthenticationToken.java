package com.bioinformatics.common.config.security;

import com.bioinformatics.shared.models.security.UserPrincipal;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.authentication.AbstractAuthenticationToken;

import java.util.Collection;

/**
 * Authentication token that carries both the validated {@link Jwt} and a rich {@link UserPrincipal}.
 *
 * <p>By exposing the principal (id, roles, data provider) directly, downstream code can inspect the
 * authenticated user without re-parsing the JWT, while still retaining access to the raw token when
 * needed.
 */
public final class UserJwtAuthenticationToken extends AbstractAuthenticationToken {

    private final Jwt jwt;
    private final UserPrincipal principal;

    /**
     * Creates an authenticated token backed by the given JWT and principal.
     *
     * @param jwt validated JWT payload
     * @param principal rich user principal derived from the JWT
     * @param authorities granted authorities for the principal
     */
    public UserJwtAuthenticationToken(Jwt jwt, UserPrincipal principal,
                                      Collection<? extends GrantedAuthority> authorities) {
        super(authorities);
        this.jwt = jwt;
        this.principal = principal;
        super.setAuthenticated(true);
    }

    @Override
    public Object getCredentials() {
        return jwt;
    }

    @Override
    public UserPrincipal getPrincipal() {
        return principal;
    }

    public Jwt getToken() {
        return jwt;
    }

    @Override
    public String getName() {
        return jwt.getSubject();
    }
}