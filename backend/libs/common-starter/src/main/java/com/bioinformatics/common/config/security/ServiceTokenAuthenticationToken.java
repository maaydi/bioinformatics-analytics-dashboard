package com.bioinformatics.common.config.security;

import lombok.Getter;
import org.jspecify.annotations.NonNull;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.Collection;
import java.util.List;

/**
 * Authentication token representing a validated service-to-service JWT ({@code type=service}).
 *
 * <p>Distinct from {@link UserJwtAuthenticationToken} (which represents user access tokens).
 * The principal is the calling service ID ({@code sub} claim), and the authorities are
 * {@code SCOPE_}-prefixed entries derived from the {@code scope} claim.
 *
 * <p>This separation allows security chains to distinguish service tokens from user tokens:
 * <ul>
 *   <li>User tokens carry {@code ROLE_} authorities → rejected on {@code /internal/**} (403)</li>
 *   <li>Service tokens carry {@code SCOPE_} authorities → accepted on {@code /internal/**} when scope matches</li>
 * </ul>
 */
public final class ServiceTokenAuthenticationToken extends AbstractAuthenticationToken {

    private final Jwt jwt;
    private final String serviceId;
    private final List<String> scopes;
    /**
     * -- GETTER --
     *
     * @return the RFC 8693 actor subject (originating user), or {@code null} when absent
     */
    @Getter
    private final String actorSub;

    /**
     * Creates an authenticated service-token token.
     *
     * @param jwt         the validated JWT
     * @param serviceId   the calling service ID ({@code sub} claim)
     * @param scopes      the scope list from the {@code scope} claim
     * @param actorSub    the RFC 8693 actor subject (originating user), or {@code null}
     * @param authorities {@code SCOPE_}-prefixed granted authorities
     */
    public ServiceTokenAuthenticationToken(Jwt jwt, String serviceId, List<String> scopes,
                                           String actorSub, Collection<? extends GrantedAuthority> authorities) {
        super(authorities);
        this.jwt = jwt;
        this.serviceId = serviceId;
        this.scopes = scopes;
        this.actorSub = actorSub;
        super.setAuthenticated(true);
    }

    @Override
    public Object getCredentials() {
        return jwt;
    }

    /**
     * @return the calling service ID ({@code sub} claim)
     */
    @Override
    public String getPrincipal() {
        return serviceId;
    }

    /**
     * @return the validated JWT
     */
    public Jwt getToken() {
        return jwt;
    }

    @Override
    public @NonNull String getName() {
        return serviceId;
    }

    public List<String> getScopes() {
        return scopes;
    }
}

