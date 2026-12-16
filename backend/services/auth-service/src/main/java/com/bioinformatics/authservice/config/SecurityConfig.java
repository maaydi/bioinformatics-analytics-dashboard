package com.bioinformatics.authservice.config;

import com.bioinformatics.common.config.security.GatewayUserAuthenticationFilter;
import com.bioinformatics.common.config.security.ResourceServerSecurityConfigurer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;

/**
 * Auth service-specific security rules.
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity
@EnableConfigurationProperties(ServiceClientProperties.class)
public class SecurityConfig {

    /**
     * Public chain for the unauthenticated auth endpoints (login and token refresh).
     *
     * <p>These endpoints must be reachable without a bearer token, so they are isolated into a
     * dedicated, higher-priority chain that permits all requests matching the login/refresh paths.
     *
     * @param http HTTP security configuration
     * @return security filter chain for public auth endpoints
     */
    @Bean
    @Order(1)
    public SecurityFilterChain publicAuthFilterChain(HttpSecurity http) {
        var paths = PathPatternRequestMatcher.withDefaults();
        return http
                .securityMatcher(new OrRequestMatcher(paths.matcher(HttpMethod.POST, "/api/v1/auth/login"),
                        paths.matcher(HttpMethod.POST, "/api/v1/auth/refresh")))
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth.anyRequest().permitAll())
                .build();
    }

    @Bean
    @Order(2)
    public SecurityFilterChain serviceClientFilterChain(HttpSecurity http, ServiceClientProperties registry,
                                                        PasswordEncoder passwordEncoder) {
        var provider = new DaoAuthenticationProvider(clientId -> {
            var client = registry.clients().get(clientId);
            if (client == null) {
                throw new UsernameNotFoundException("Unknown service client");
            }
            return User.withUsername(clientId).password(client.secretHash()).authorities("SERVICE_CLIENT").build();
        });
        provider.setPasswordEncoder(passwordEncoder);

        return http
                .securityMatcher(PathPatternRequestMatcher.withDefaults()
                        .matcher(HttpMethod.POST, "/api/v1/auth/client-credentials"))
                .authenticationManager(new ProviderManager(provider))
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .httpBasic(Customizer.withDefaults())
                .authorizeHttpRequests(auth -> auth.anyRequest().hasAuthority("SERVICE_CLIENT"))
                .build();
    }

    /**
     * Default stateless security chain for the auth service.
     *
     * @param http HTTP security configuration
     * @param jwtDecoder decoder used to validate bearer tokens
     * @param headerAuthenticationFilter optional gateway header-authentication fallback filter
     * @return configured security filter chain
     */
    @Bean
    public SecurityFilterChain securityFilterChain(final HttpSecurity http, JwtDecoder jwtDecoder,
                                                   ObjectProvider<GatewayUserAuthenticationFilter> headerAuthenticationFilter) {
        http
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(
                                "/actuator/health",
                                "/actuator/health/**",
                                "/actuator/info").permitAll()
                        .anyRequest().authenticated()
                );

        ResourceServerSecurityConfigurer.configure(http, jwtDecoder, headerAuthenticationFilter);

        return http.build();
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(12);
    }

    @Bean
    public AuthenticationManager authenticationManager(final AuthenticationConfiguration config) {
        return config.getAuthenticationManager();
    }
}