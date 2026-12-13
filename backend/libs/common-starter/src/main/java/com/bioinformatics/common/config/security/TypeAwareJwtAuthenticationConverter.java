package com.bioinformatics.common.config.security;

import com.bioinformatics.shared.models.security.AppClaims;
import com.bioinformatics.shared.models.security.TypeClaimValue;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * Dispatches JWT-to-authentication conversion based on the {@code type} claim.
 *
 * <ul>
 *   <li>{@code type=service} → {@link ServiceTokenAuthenticationConverter} (produces {@code SCOPE_} authorities)</li>
 *   <li>{@code type=access} or absent → {@link CustomJwtAuthenticationConverter} (produces {@code ROLE_} authorities)</li>
 * </ul>
 *
 * <p>This allows a single {@code JwtAuthenticationProvider} to handle both user and service
 * tokens, while the resulting authentication tokens carry distinct authority prefixes that
 * security chains can use to enforce scope-based access on {@code /internal/**} endpoints.
 */
public class TypeAwareJwtAuthenticationConverter implements Converter<Jwt, AbstractAuthenticationToken> {

    private final CustomJwtAuthenticationConverter userConverter;
    private final ServiceTokenAuthenticationConverter serviceConverter;

    /**
     * Creates a type-aware converter with the default user and service converters.
     */
    public TypeAwareJwtAuthenticationConverter() {
        this(CustomJwtAuthenticationConverter.jwtAuthenticationConverter(), new ServiceTokenAuthenticationConverter());
    }

    /**
     * Creates a type-aware converter with the specified sub-converters.
     *
     * @param userConverter    converter for user access tokens
     * @param serviceConverter converter for service tokens
     */
    public TypeAwareJwtAuthenticationConverter(CustomJwtAuthenticationConverter userConverter,
                                                ServiceTokenAuthenticationConverter serviceConverter) {
        this.userConverter = userConverter;
        this.serviceConverter = serviceConverter;
    }

    /**
     * Routes the JWT to the appropriate converter based on the {@code type} claim.
     *
     * @param jwt validated JWT
     * @return the converted authentication token
     */
    @Override
    public AbstractAuthenticationToken convert(Jwt jwt) {
        var type = jwt.getClaimAsString(AppClaims.TYPE.getClaim());
        if (TypeClaimValue.SERVICE_TOKEN.getValue().equals(type)) {
            return serviceConverter.convert(jwt);
        }
        return userConverter.convert(jwt);
    }
}

