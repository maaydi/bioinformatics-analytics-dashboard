package com.bioinformatics.auditservice.config;

import com.bioinformatics.auditservice.controller.AuditLogController;
import com.bioinformatics.auditservice.dto.AuditSearchRequest;
import com.bioinformatics.auditservice.service.AuditService;
import com.bioinformatics.common.config.jwt.JwtDecoderConfig;
import com.bioinformatics.common.config.security.GatewayUserAuthenticationFilter;
import com.bioinformatics.gene.model.v1.PageResponse;
import com.bioinformatics.shared.models.security.UserPrincipal;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import java.util.List;
import java.util.Map;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;

import static com.bioinformatics.shared.models.security.Constants.*;
import static com.bioinformatics.shared.models.security.AppClaims.ROLES;
import static com.bioinformatics.shared.models.security.AppClaims.TYPE;
import static com.bioinformatics.shared.models.security.TypeClaimValue.ACCESS_TOKEN;
import static com.bioinformatics.shared.models.security.TypeClaimValue.REFRESH_TOKEN;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringJUnitConfig(SecurityConfigTest.Config.class)
@WebAppConfiguration
@TestPropertySource(properties = {
        "app.security.header-auth.enabled=false",
        "common.jwt.secret=" + SecurityConfigTest.JWT_SECRET,
        "common.jwt.issuer=" + SecurityConfigTest.JWT_ISSUER,
        "common.jwt.audience=" + SecurityConfigTest.JWT_AUDIENCE
})
class SecurityConfigTest {

    private static final String AUDIT_PATH = "/api/v1/admin/audit";
    static final String JWT_SECRET = "test-signing-secret-for-jwt-32bytes";
    static final String JWT_ISSUER = "bioinformatics-auth";
    static final String JWT_AUDIENCE = "bioinformatics-dashboard-clients";
    private static final String SEARCH_REQUEST = """
            {"page":0,"size":20,"metadata":{}}
            """;

    @Autowired
    private WebApplicationContext context;
    @Autowired
    private FilterChainProxy securityFilterChain;
    @Autowired
    private AuditLogController controller;
    @MockitoBean
    private AuditService service;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(securityFilterChain).build();
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @ParameterizedTest
    @ValueSource(strings = {"/actuator/health", "/actuator/health/liveness", "/actuator/health/readiness"})
    void healthProbesRemainPublic(String path) throws Exception {
        mvc.perform(get(path)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"ADMIN", "ROLE_ADMIN"})
    void bearerAdminCanSearchWithoutCsrfAndDoesNotCreateSession(String role) throws Exception {
        when(service.listAuditLogs(any(AuditSearchRequest.class)))
                .thenReturn(new PageResponse<>(List.of(), 0, 20, 0L, 0));

        mvc.perform(post(AUDIT_PATH).contentType(MediaType.APPLICATION_JSON).content(SEARCH_REQUEST)
                        .header(HttpHeaders.AUTHORIZATION, BEARER + jwt("admin", List.of(role), ACCESS_TOKEN.getValue())))
                .andExpect(status().isOk())
                .andExpect(result -> assertThat(result.getRequest().getSession(false)).isNull());

        mvc.perform(post(AUDIT_PATH).contentType(MediaType.APPLICATION_JSON).content(SEARCH_REQUEST))
                .andExpect(status().isUnauthorized());
        verify(service).listAuditLogs(any(AuditSearchRequest.class));
    }

    @Test
    void anonymousAuditSearchIsUnauthorized() throws Exception {
        mvc.perform(post(AUDIT_PATH).contentType(MediaType.APPLICATION_JSON).content(SEARCH_REQUEST))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(service);
    }

    @Test
    void nonAdminBearerIsForbidden() throws Exception {
        mvc.perform(post(AUDIT_PATH).contentType(MediaType.APPLICATION_JSON).content(SEARCH_REQUEST)
                        .header(HttpHeaders.AUTHORIZATION, BEARER + jwt("user", List.of(USER_ROLE), ACCESS_TOKEN.getValue())))
                .andExpect(status().isForbidden());
        verifyNoInteractions(service);
    }

    @Test
    void roleHeaderWithoutUserIdentityDoesNotAuthenticate() throws Exception {
        mvc.perform(post(AUDIT_PATH).contentType(MediaType.APPLICATION_JSON).content(SEARCH_REQUEST)
                        .header(USER_ROLE_HEADER, ADMIN_ROLE))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(service);
    }

    @Test
    void nonHealthEndpointsRequireBearerAuthentication() throws Exception {
        mvc.perform(get("/actuator/info")).andExpect(status().isUnauthorized());
        mvc.perform(get("/actuator/info").header(USER_ID_HEADER, "user").header(USER_ROLE_HEADER, USER_ROLE))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void bearerPrincipalUsesSubjectAndRolesInsteadOfSpoofedIdentityHeaders() throws Exception {
        mvc.perform(get("/test/principal")
                        .header(HttpHeaders.AUTHORIZATION, BEARER + jwt("jwt-user", List.of(USER_ROLE), ACCESS_TOKEN.getValue()))
                        .header(USER_ID_HEADER, "spoofed-admin")
                        .header(USER_ROLE_HEADER, ADMIN_ROLE)
                        .header(DATA_PROVIDER_HEADER, "file"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value("jwt-user"))
                .andExpect(jsonPath("$.roles[0]").value(USER_ROLE))
                .andExpect(jsonPath("$.dataProvider").value("file"));
    }

    @Test
    void rejectsRefreshTokenOnProtectedServiceEndpoint() throws Exception {
        mvc.perform(get("/test/principal")
                        .header(HttpHeaders.AUTHORIZATION, BEARER + jwt("jwt-user", List.of(USER_ROLE), REFRESH_TOKEN.getValue())))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void rejectsInvalidBearerInsteadOfFallingBackToHeaders() throws Exception {
        var invalidJwt = Jwts.builder().issuer(JWT_ISSUER).subject("spoofed-admin")
                .audience().add(JWT_AUDIENCE).and()
                .issuedAt(new Date()).expiration(Date.from(Instant.now().plusSeconds(300)))
                .claim(TYPE.getClaim(), ACCESS_TOKEN.getValue())
                .claim(ROLES.getClaim(), List.of(ADMIN_ROLE))
                .signWith(Keys.hmacShaKeyFor("another-signing-secret-key-32bytes".getBytes(StandardCharsets.UTF_8)))
                .compact();

        mvc.perform(post(AUDIT_PATH).contentType(MediaType.APPLICATION_JSON).content(SEARCH_REQUEST)
                        .header(HttpHeaders.AUTHORIZATION, BEARER + invalidJwt)
                        .header(USER_ID_HEADER, "header-admin")
                        .header(USER_ROLE_HEADER, ADMIN_ROLE))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(service);
    }

    @Test
    void methodSecurityProtectsDirectControllerInvocations() {
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated("user", null,
                        AuthorityUtils.createAuthorityList("ROLE_USER")));

        assertThatThrownBy(() -> controller.listAuditLogs(AuditSearchRequest.builder().page(0).size(20).build()))
                .isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(service);
    }

    @TestConfiguration(proxyBeanMethods = false)
    @EnableWebMvc
    @Import({SecurityConfig.class, GatewayUserAuthenticationFilter.class, JwtDecoderConfig.class,
            AuditLogController.class, ProbeController.class})
    static class Config {
    }

    @RestController
    static class ProbeController {

        @GetMapping({"/actuator/health", "/actuator/health/liveness", "/actuator/health/readiness"})
        Map<String, String> health() {
            return Map.of("status", "UP");
        }

        @GetMapping("/actuator/info")
        Map<String, String> info() {
            return Map.of();
        }

        @GetMapping("/test/principal")
        Map<String, Object> principal() {
            var principal = (UserPrincipal) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
            return Map.of("userId", principal.id(), "roles", principal.roles(), "dataProvider", principal.dataProvider());
        }
    }

    /**
     * Builds a signed access/refresh token for the given subject and roles, using the shared test
     * signing secret so the resource-server decoder can validate it.
     *
     * @param subject token subject (user id)
     * @param roles roles to embed in the token
     * @param type token type claim value (access or refresh)
     * @return compact JWT string
     */
    private static String jwt(String subject, List<String> roles, String type) {
        return Jwts.builder().issuer(JWT_ISSUER).subject(subject)
                .audience().add(JWT_AUDIENCE).and()
                .issuedAt(new Date()).expiration(Date.from(Instant.now().plusSeconds(300)))
                .claim(TYPE.getClaim(), type)
                .claim(ROLES.getClaim(), roles)
                .signWith(Keys.hmacShaKeyFor(JWT_SECRET.getBytes(StandardCharsets.UTF_8)))
                .compact();
    }
}