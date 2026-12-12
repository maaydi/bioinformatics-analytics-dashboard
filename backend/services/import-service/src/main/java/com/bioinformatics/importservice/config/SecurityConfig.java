package com.bioinformatics.importservice.config;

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

import static com.bioinformatics.shared.models.security.Constants.ADMIN_ROLE;

/**
 * Spring Security configuration.
 *
 * <p>Authorization matrix is defined in documentation/overview.md §13.
 * Rules:
 * <ul>
 *   <li>ROLE_USER:   GET /api/analytics/**</li>
 * </ul>
 *
 * <p>Stateless JWT session — CSRF disabled (see NFR §12.4).
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    /**
     * Builds the stateless security chain for the import service.
     *
     * @param http HTTP security configuration
     * @param jwtDecoder decoder used to validate bearer tokens
     * @param headerAuthenticationFilter optional gateway header-authentication fallback filter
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
                        .requestMatchers("/api/v1/admin/import/**").hasRole(ADMIN_ROLE)
                        .anyRequest().authenticated()
                );

        ResourceServerSecurityConfigurer.configure(http, jwtDecoder, headerAuthenticationFilter);

        return http.build();
    }


    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration config) {
        return config.getAuthenticationManager();
    }
}