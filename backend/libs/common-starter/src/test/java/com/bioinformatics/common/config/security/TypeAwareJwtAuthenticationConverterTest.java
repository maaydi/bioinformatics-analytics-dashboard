package com.bioinformatics.common.config.security;

import org.junit.jupiter.api.Test;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class TypeAwareJwtAuthenticationConverterTest {

    private final TypeAwareJwtAuthenticationConverter converter = new TypeAwareJwtAuthenticationConverter();

    @Test
    void routesServiceTokenToServiceConverter() {
        var jwt = buildToken("service", "import-service", "catalog:read catalog:write", null);
        var token = converter.convert(jwt);

        assertThat(token).isInstanceOf(ServiceTokenAuthenticationToken.class);
        var serviceToken = (ServiceTokenAuthenticationToken) token;
        assertThat(serviceToken.getPrincipal()).isEqualTo("import-service");
        assertThat(serviceToken.getScopes()).containsExactly("catalog:read", "catalog:write");
        assertThat(serviceToken.getAuthorities())
                .extracting(GrantedAuthority::getAuthority)
                .containsExactly("SCOPE_catalog:read", "SCOPE_catalog:write");
    }

    @Test
    void routesAccessTokenToUserConverter() {
        var jwt = buildToken("access", "user-123", null, List.of("ADMIN", "USER"));
        var token = converter.convert(jwt);

        assertThat(token).isInstanceOf(UserJwtAuthenticationToken.class);
        var userToken = (UserJwtAuthenticationToken) token;
        assert userToken.getPrincipal() != null;
        assertThat(userToken.getPrincipal().id()).isEqualTo("user-123");
        assertThat(userToken.getPrincipal().roles()).containsExactly("ADMIN", "USER");
        assertThat(userToken.getAuthorities())
                .extracting(GrantedAuthority::getAuthority)
                .containsExactly("ROLE_ADMIN", "ROLE_USER");
    }

    @Test
    void routesTokenWithoutTypeToUserConverter() {
        var jwt = buildToken(null, "user-456", null, List.of("USER"));
        var token = converter.convert(jwt);

        assertThat(token).isInstanceOf(UserJwtAuthenticationToken.class);
    }

    @Test
    void serviceTokenAuthoritiesAreDistinctFromUserTokenAuthorities() {
        var serviceJwt = buildToken("service", "import-service", "catalog:read", null);
        var serviceToken = (ServiceTokenAuthenticationToken) converter.convert(serviceJwt);

        var userJwt = buildToken("access", "user-123", null, List.of("USER"));
        var userToken = (UserJwtAuthenticationToken) converter.convert(userJwt);

        assert serviceToken != null;
        var serviceAuthorities = serviceToken.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority).toList();
        assert userToken != null;
        var userAuthorities = userToken.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority).toList();

        assertThat(serviceAuthorities).doesNotContainAnyElementsOf(userAuthorities);
        assertThat(userAuthorities).doesNotContainAnyElementsOf(serviceAuthorities);
    }

    @Test
    void serviceTokenWithActorSub() {
        var jwt = Jwt.withTokenValue("test")
                .header("alg", "HS256")
                .subject("import-service")
                .audience(Collections.singleton("gene-service"))
                .issuer("bioinformatics-auth")
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300))
                .claim("type", "service")
                .claim("scope", "catalog:read")
                .claim("act", Map.of("sub", "admin-user"))
                .build();
        var token = (ServiceTokenAuthenticationToken) converter.convert(jwt);

        assert token != null;
        assertThat(token.getActorSub()).isEqualTo("admin-user");
    }

    private static Jwt buildToken(String type, String sub, String scope, List<String> roles) {
        var builder = Jwt.withTokenValue("test")
                .header("alg", "HS256")
                .subject(sub)
                .audience(Collections.singleton("bioinformatics-dashboard-clients"))
                .issuer("bioinformatics-auth")
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(3600));
        if (type != null) {
            builder.claim("type", type);
        }
        if (scope != null) {
            builder.claim("scope", scope);
        }
        if (roles != null) {
            builder.claim("roles", roles);
        }
        return builder.build();
    }
}

