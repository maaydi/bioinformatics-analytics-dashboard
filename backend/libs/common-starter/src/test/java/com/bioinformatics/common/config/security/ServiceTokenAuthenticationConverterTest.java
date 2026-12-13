package com.bioinformatics.common.config.security;

import org.junit.jupiter.api.Test;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ServiceTokenAuthenticationConverterTest {

    private final ServiceTokenAuthenticationConverter converter = new ServiceTokenAuthenticationConverter();

    @Test
    void convertsServiceTokenWithScopes() {
        var jwt = buildServiceToken("import-service", "catalog:read catalog:write", null);
        var token = (ServiceTokenAuthenticationToken) converter.convert(jwt);

        assert token != null;
        assertThat(token.getPrincipal()).isEqualTo("import-service");
        assertThat(token.getScopes()).containsExactly("catalog:read", "catalog:write");
        assertThat(token.getActorSub()).isNull();
        assertThat(token.getToken()).isSameAs(jwt);
        assertThat(token.getAuthorities())
                .extracting(GrantedAuthority::getAuthority)
                .containsExactly("SCOPE_catalog:read", "SCOPE_catalog:write");
    }

    @Test
    void convertsServiceTokenWithActorSub() {
        var jwt = buildServiceToken("import-service", "catalog:read", "admin-user-123");
        var token = (ServiceTokenAuthenticationToken) converter.convert(jwt);

        assert token != null;
        assertThat(token.getActorSub()).isEqualTo("admin-user-123");
        assertThat(token.getScopes()).containsExactly("catalog:read");
    }

    @Test
    void convertsServiceTokenWithSingleScope() {
        var jwt = buildServiceToken("analytics-service", "catalog:read", null);
        var token = (ServiceTokenAuthenticationToken) converter.convert(jwt);

        assert token != null;
        assertThat(token.getScopes()).containsExactly("catalog:read");
        assertThat(token.getAuthorities())
                .extracting(GrantedAuthority::getAuthority)
                .containsExactly("SCOPE_catalog:read");
    }

    @Test
    void handlesScopeWithExtraWhitespace() {
        var jwt = buildServiceToken("import-service", "  catalog:read   catalog:write  ", null);
        var token = (ServiceTokenAuthenticationToken) converter.convert(jwt);

        assert token != null;
        assertThat(token.getScopes()).containsExactly("catalog:read", "catalog:write");
    }

    @Test
    void handlesEmptyScope() {
        var jwt = buildServiceToken("import-service", "", null);
        var token = (ServiceTokenAuthenticationToken) converter.convert(jwt);

        assert token != null;
        assertThat(token.getScopes()).isEmpty();
        assertThat(token.getAuthorities()).isEmpty();
    }

    @Test
    void handlesNullScope() {
        var jwt = Jwt.withTokenValue("test")
                .header("alg", "HS256")
                .subject("import-service")
                .audience(List.of("gene-service"))
                .issuer("bioinformatics-auth")
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300))
                .claim("type", "service")
                .build();
        var token = (ServiceTokenAuthenticationToken) converter.convert(jwt);

        assert token != null;
        assertThat(token.getScopes()).isEmpty();
        assertThat(token.getAuthorities()).isEmpty();
    }

    @Test
    void handlesActClaimAsNonMap() {
        var jwt = Jwt.withTokenValue("test")
                .header("alg", "HS256")
                .subject("import-service")
                .audience(List.of("gene-service"))
                .issuer("bioinformatics-auth")
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300))
                .claim("type", "service")
                .claim("scope", "catalog:read")
                .claim("act", "not-a-map")
                .build();
        var token = (ServiceTokenAuthenticationToken) converter.convert(jwt);

        assert token != null;
        assertThat(token.getActorSub()).isNull();
    }

    private static Jwt buildServiceToken(String sub, String scope, String actorSub) {
        var builder = Jwt.withTokenValue("test")
                .header("alg", "HS256")
                .subject(sub)
                .audience(Collections.singleton("gene-service"))
                .issuer("bioinformatics-auth")
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300))
                .claim("type", "service");
        if (scope != null) {
            builder.claim("scope", scope);
        }
        if (actorSub != null) {
            builder.claim("act", Map.of("sub", actorSub));
        }
        return builder.build();
    }
}

