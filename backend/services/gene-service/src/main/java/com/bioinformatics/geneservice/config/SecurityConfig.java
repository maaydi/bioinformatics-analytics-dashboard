package com.bioinformatics.geneservice.config;

import com.bioinformatics.common.config.security.GatewayUserAuthenticationFilter;
import com.bioinformatics.common.config.security.ResourceServerSecurityConfigurer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Spring Security configuration for the dashboard application.
 *
 * <p>The application uses a gateway-authenticated, stateless security model in which authenticated requests are
 * validated upstream and then authorized via role checks on controller methods. This configuration centralizes the
 * HTTP security policy and keeps the authorization matrix predictable across the dashboard API.</p>
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    /**
     * Builds the HTTP security chain for the dashboard API.
     *
     * @param http HTTP security builder
     * @return configured security filter chain
     */
    @Bean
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
