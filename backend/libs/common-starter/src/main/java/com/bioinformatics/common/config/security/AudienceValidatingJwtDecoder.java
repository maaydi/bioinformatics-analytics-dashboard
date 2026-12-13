package com.bioinformatics.common.config.security;

import com.bioinformatics.shared.models.security.AppClaims;
import com.bioinformatics.shared.models.security.TypeClaimValue;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;

import java.util.Set;

/**
 * Wraps a {@link JwtDecoder} to enforce audience validation for service tokens.
 *
 * <p>The shared {@code JwtDecoderConfig} validator checks audience for user access tokens
 * ({@code type=access}) but intentionally leaves service-token audience validation to the
 * receiving service (ARCH-002 task 3.6). This wrapper adds that check: a service token's
 * {@code aud} claim must contain the receiving service's own name.
 *
 * <p>User access tokens pass through unchanged — their audience is already validated by
 * the underlying decoder.
 */
public class AudienceValidatingJwtDecoder implements JwtDecoder {

    private final JwtDecoder delegate;
    private final Set<String> expectedAudiences;

    /**
     * @param delegate          the underlying JWT decoder
     * @param expectedAudiences the audience values that service tokens must contain
     */
    public AudienceValidatingJwtDecoder(JwtDecoder delegate, Set<String> expectedAudiences) {
        this.delegate = delegate;
        this.expectedAudiences = expectedAudiences;
    }

    /**
     * Decodes the token and, if it is a service token, validates that its audience
     * matches one of the expected service names.
     *
     * @param tokenValue compact serialized JWT
     * @return the decoded JWT
     * @throws BadJwtException if the token is invalid or the service-token audience does not match
     */
    @Override
    public Jwt decode(String tokenValue) {
        var jwt = delegate.decode(tokenValue);
        var type = jwt.getClaimAsString(AppClaims.TYPE.getClaim());
        if (TypeClaimValue.SERVICE_TOKEN.getValue().equals(type)) {
            var audiences = jwt.getAudience();
            if (audiences == null || audiences.stream().noneMatch(expectedAudiences::contains)) {
                throw new BadJwtException(
                        "Service token audience does not match expected service. Expected one of: "
                                + expectedAudiences + ", got: " + audiences);
            }
        }
        return jwt;
    }
}

