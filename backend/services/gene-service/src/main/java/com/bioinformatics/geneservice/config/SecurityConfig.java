package com.bioinformatics.geneservice.config;

import com.bioinformatics.common.config.security.AudienceValidatingJwtDecoder;
import com.bioinformatics.common.config.security.GatewayUserAuthenticationFilter;
import com.bioinformatics.common.config.security.ResourceServerSecurityConfigurer;
import com.bioinformatics.common.config.security.TypeAwareJwtAuthenticationConverter;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationProvider;
import org.springframework.security.oauth2.server.resource.web.BearerTokenAuthenticationEntryPoint;
import org.springframework.security.oauth2.server.resource.web.access.BearerTokenAccessDeniedHandler;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.servlet.HandlerExceptionResolver;

import java.util.Set;

/**
 * Spring Security configuration for the gene-service.
 *
 * <p>Two security chains are defined:
 * <ol>
 *   <li><b>Internal chain</b> ({@code /internal/**}) — requires a service token ({@code type=service})
 *       with the required {@code catalog:*} scope. User tokens ({@code type=access})
 *       are rejected with 403; missing tokens are rejected with 401. Header-based authentication
 *       ({@code X-User-*}) is not accepted on internal endpoints.</li>
 *   <li><b>Public chain</b> (all other paths) — standard user-token authentication with
 *       optional gateway header fallback during the P3 transition.</li>
 * </ol>
 *
 * <p>See ARCH-002 §3.3 (Internal API v1) and §3.5 (Trust model) for the normative design.
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    /**
     * Security chain for {@code /internal/**} endpoints.
     *
     * <p>Requires a valid service token ({@code type=service}) carrying at least one
     * {@code catalog:*} scope. User access tokens are rejected (403) because they carry
     * {@code ROLE_} authorities, not {@code SCOPE_catalog:*}. Missing or invalid tokens
     * result in 401.
     *
     * <p>Ingestion and export count require their own scopes; other v1 reads require
     * {@code catalog:read}.
     *
     * <p>The bearer-token handlers set the status and the {@code WWW-Authenticate} header. The shared exception
     * handler then writes the error envelope, as for any other error of the internal API.
     *
     * @param http              HTTP security builder
     * @param jwtDecoder        JWT decoder for bearer token validation
     * @param serviceName       audience that a service token must have
     * @param exceptionResolver MVC resolver that leads to the shared exception handler
     * @return configured security filter chain for internal endpoints
     */
    @Bean
    @Order(1)
    public SecurityFilterChain internalSecurityFilterChain(HttpSecurity http, JwtDecoder jwtDecoder,
                                                           @Value("${spring.application.name:gene-service}") String serviceName,
                                                           @Qualifier("handlerExceptionResolver") HandlerExceptionResolver exceptionResolver) {
        var unauthorized = new BearerTokenAuthenticationEntryPoint();
        var forbidden = new BearerTokenAccessDeniedHandler();
        var audienceValidatingDecoder = new AudienceValidatingJwtDecoder(jwtDecoder, Set.of(serviceName));
        http
                .securityMatcher("/internal/**")
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.POST, "/internal/v1/exports/gene-count")
                        .hasAuthority("SCOPE_catalog:export-count")
                        .requestMatchers("/internal/v1/protein-ingestions/**").hasAuthority("SCOPE_catalog:write")
                        .requestMatchers("/internal/v1/**").hasAuthority("SCOPE_catalog:read")
                )
                .oauth2ResourceServer(oauth2 -> oauth2
                        .authenticationEntryPoint((request, response, exception) -> {
                            unauthorized.commence(request, response, exception);
                            exceptionResolver.resolveException(request, response, null, exception);
                        })
                        .accessDeniedHandler((request, response, exception) -> {
                            forbidden.handle(request, response, exception);
                            exceptionResolver.resolveException(request, response, null, exception);
                        })
                        .jwt(jwt -> {
                            var provider = new JwtAuthenticationProvider(audienceValidatingDecoder);
                            provider.setJwtAuthenticationConverter(new TypeAwareJwtAuthenticationConverter());
                            jwt.authenticationManager(new ProviderManager(provider));
                        })
                );

        return http.build();
    }

    /**
     * Security chain for all public ({@code /api/**}) and other endpoints.
     *
     * <p>Accepts user access tokens ({@code type=access}) and, during the P3 transition,
     * gateway-supplied {@code X-User-*} headers. Service tokens are also accepted here
     * (they carry {@code SCOPE_} authorities) but the {@code @PreAuthorize} role checks
     * on controllers will reject them since they lack {@code ROLE_} authorities.
     *
     * @param http                     HTTP security builder
     * @param jwtDecoder               JWT decoder for bearer token validation
     * @param headerAuthenticationFilter optional gateway header-authentication fallback filter
     * @return configured security filter chain for public endpoints
     */
    @Bean
    @Order(2)
    public SecurityFilterChain securityFilterChain(HttpSecurity http, JwtDecoder jwtDecoder,
                                                   ObjectProvider<GatewayUserAuthenticationFilter> headerAuthenticationFilter) {
        http
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/actuator/health", "/actuator/health/**").permitAll()
                        .requestMatchers("/api/**").authenticated()
                        .anyRequest().authenticated()
                );

        ResourceServerSecurityConfigurer.configure(http, jwtDecoder, headerAuthenticationFilter);

        return http.build();
    }

    /**
     * Exposes the authentication manager used by the application context.
     *
     * @param config Spring authentication configuration
     * @return authentication manager bean
     * @throws Exception when the authentication manager cannot be constructed
     */
    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration config)
            throws Exception {
        return config.getAuthenticationManager();
    }
}