package com.bioinformatics.common.config.security;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationProvider;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;

/**
 * Shared helper for wiring OAuth2 resource-server JWT validation into a {@link HttpSecurity} chain.
 *
 * <p>Encapsulates the common configuration used by every microservice: a {@link JwtAuthenticationProvider}
 * backed by the shared {@link JwtDecoder}, the data-provider enrichment filter, and the optional
 * gateway header-authentication fallback. Centralizing this avoids each service re-implementing the
 * same filter ordering and provider setup.
 */
public final class ResourceServerSecurityConfigurer {

    private ResourceServerSecurityConfigurer() {
    }

    /**
     * Configures resource-server JWT authentication and the supporting filters on the given chain.
     *
     * @param http HTTP security configuration to configure
     * @param jwtDecoder decoder used to validate bearer tokens
     * @param headerAuthenticationFilter optional gateway header-authentication fallback filter
     */
    public static void configure(HttpSecurity http, JwtDecoder jwtDecoder,
                                 ObjectProvider<GatewayUserAuthenticationFilter> headerAuthenticationFilter) {
        var provider = new JwtAuthenticationProvider(jwtDecoder);
        provider.setJwtAuthenticationConverter(CustomJwtAuthenticationConverter.jwtAuthenticationConverter());
        http.oauth2ResourceServer(oauth2 -> oauth2
                .jwt(jwt -> jwt.authenticationManager(new ProviderManager(provider)))
        );

        var dataProviderFilter = new JwtDataProviderFilter();
        http.addFilterAfter(dataProviderFilter, BearerTokenAuthenticationFilter.class);

        var fallbackFilter = headerAuthenticationFilter.getIfAvailable();
        if (fallbackFilter != null) {
            http.addFilterAfter(fallbackFilter, JwtDataProviderFilter.class);
        }
    }
}