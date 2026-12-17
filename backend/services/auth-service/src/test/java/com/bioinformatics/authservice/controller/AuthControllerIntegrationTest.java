package com.bioinformatics.authservice.controller;

import com.bioinformatics.authservice.dto.*;
import com.bioinformatics.authservice.entity.AppUser;
import com.bioinformatics.authservice.repository.AppUserRepository;
import com.bioinformatics.authservice.repository.RefreshTokenRepository;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.client.RestTestClient;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.bioinformatics.shared.models.security.AppClaims.ROLES;
import static com.bioinformatics.shared.models.security.AppClaims.TYPE;
import static com.bioinformatics.shared.models.security.Constants.*;
import static com.bioinformatics.shared.models.security.TypeClaimValue.ACCESS_TOKEN;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class AuthControllerIntegrationTest {

    private static final String AUTH_BASE_URL = "/api/v1/auth";
    private static final String CLIENT_CREDENTIALS_URL = AUTH_BASE_URL + "/client-credentials";
    private static final String SERVICE_CLIENT_ID = "import-service";
    private static final String SERVICE_CLIENT_SECRET = UUID.randomUUID().toString();
    private static final String JWT_SECRET = "test-signing-secret-for-jwt-32bytes";
    private static final String JWT_ISSUER = "bioinformatics-auth";
    private static final String JWT_AUDIENCE = "bioinformatics-dashboard-clients";

    @Autowired
    private RestTestClient restClient;

    @Autowired
    private AppUserRepository appUserRepository;

    @Autowired
    private RefreshTokenRepository refreshTokenRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JwtDecoder jwtDecoder;

    @DynamicPropertySource
    static void serviceClientRegistration(DynamicPropertyRegistry registry) {
        var hash = new BCryptPasswordEncoder(4).encode(SERVICE_CLIENT_SECRET);
        var prefix = "app.service-auth.clients." + SERVICE_CLIENT_ID + ".";
        registry.add(prefix + "secret-hash", () -> hash);
        registry.add(prefix + "audience", () -> "gene-service");
        registry.add(prefix + "scopes[0]", () -> "catalog:read");
    }


    @BeforeEach
    void setUp() {
        refreshTokenRepository.deleteAll();
        appUserRepository.deleteAll();
        appUserRepository.save(user("alice", "secret", "ROLE_USER"));
        appUserRepository.save(user("admin", "admin123", "ROLE_ADMIN"));
    }

    @Test
    void login_shouldReturnAccessAndRefreshTokens() {
        restClient.post()
                .uri(AUTH_BASE_URL + "/login")
                .body(new LoginRequest("alice", "secret"))
                .exchange()
                .expectStatus().isEqualTo(HttpStatus.OK)
                .expectBody(TokenResponse.class)
                .consumeWith(result -> {
                    var body = result.getResponseBody();
                    assertThat(body).isNotNull();
                    assertThat(body.accessToken()).isNotBlank();
                    assertThat(body.refreshToken()).isNotBlank();
                    assertThat(body.tokenType()).isEqualTo("Bearer");
                    assertThat(body.expiresIn()).isGreaterThan(0);
                });
    }

    @Test
    void refresh_shouldIssueNewPairWhenRefreshTokenValid() {
        var loginResult = login("alice", "secret");

        restClient.post()
                .uri(AUTH_BASE_URL + "/refresh")
                .header(HttpHeaders.AUTHORIZATION, BEARER + "stale-access-token")
                .body(new RefreshRequest(loginResult.refreshToken()))
                .exchange()
                .expectStatus().isOk()
                .expectBody(TokenResponse.class)
                .consumeWith(result -> {
                    var body = result.getResponseBody();
                    assertThat(body).isNotNull();
                    assertThat(body.accessToken()).isNotBlank();
                    assertThat(body.refreshToken()).isNotBlank();
                    assertThat(body.refreshToken()).isNotEqualTo(loginResult.refreshToken());
                });
    }

    @Test
    void login_shouldNotExposeLegacyPath() {
        restClient.post()
                .uri("/api/auth/login")
                .body(new LoginRequest("alice", "secret"))
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void login_shouldReturn400WhenPayloadIsInvalid() {
        restClient.post()
                .uri(AUTH_BASE_URL + "/login")
                .body(new LoginRequest("", ""))
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody(ProblemDetail.class)
                .consumeWith(result -> {
                    var body = result.getResponseBody();
                    assertThat(body).isNotNull();
                    assertThat(body.getTitle()).isEqualTo("Bad Request");
                });
    }

    @Test
    void logout_shouldRevokeRefreshTokenAndReturnNoContent() {
        var loginResult = login("alice", "secret");

        restClient.post()
                .uri(AUTH_BASE_URL + "/logout")
                .header(HttpHeaders.AUTHORIZATION, BEARER + loginResult.accessToken())
                .exchange()
                .expectStatus().isNoContent();

        restClient.post()
                .uri(AUTH_BASE_URL + "/refresh")
                .body(new RefreshRequest(loginResult.refreshToken()))
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void updatePassword_shouldChangePasswordAndRevokeExistingRefreshToken() {
        var loginResult = login("alice", "secret");

        restClient.put()
                .uri(AUTH_BASE_URL + "/password")
                .header(HttpHeaders.AUTHORIZATION, BEARER + jwt("alice", List.of(USER_ROLE)))
                .body(new ChangePasswordRequest("secret", "NewPassword123"))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.success").isEqualTo(true)
                .jsonPath("$.message").isEqualTo("Password changed successfully.");

        restClient.post()
                .uri(AUTH_BASE_URL + "/refresh")
                .body(new RefreshRequest(loginResult.refreshToken()))
                .exchange()
                .expectStatus().isUnauthorized();

        restClient.post()
                .uri(AUTH_BASE_URL + "/login")
                .body(new LoginRequest("alice", "secret"))
                .exchange()
                .expectStatus().isUnauthorized();

        restClient.post()
                .uri(AUTH_BASE_URL + "/login")
                .body(new LoginRequest("alice", "NewPassword123"))
                .exchange()
                .expectStatus().isOk();
    }

    @Test
    void updatePassword_shouldReturn400WhenNewPasswordIsInvalid() {
        var loginResult = login("alice", "secret");

        restClient.put()
                .uri(AUTH_BASE_URL + "/password")
                .header(HttpHeaders.AUTHORIZATION, BEARER + jwt("analytics_user", List.of(USER_ROLE)))
                .body(new ChangePasswordRequest("secret", "Abcdef"))
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody(ProblemDetail.class)
                .consumeWith(result -> {
                    var body = result.getResponseBody();
                    assertThat(body).isNotNull();
                    assertThat(body.getProperties()).containsKey("error");
                    assert body.getProperties() != null;
                    assertThat(body.getProperties().get("error").equals("Bad Request"));
                });
    }

    @Test
    void serviceToken_shouldReturnShortLivedTokenForAdmin() {
        var adminLogin = login("admin", "admin123");

        restClient.post()
                .uri(AUTH_BASE_URL + "/service-token")
                .header(HttpHeaders.AUTHORIZATION, BEARER + jwt("admin", List.of(ADMIN_ROLE)))
                .exchange()
                .expectStatus().isOk()
                .expectBody(TokenResponse.class)
                .consumeWith(result -> {
                    var body = result.getResponseBody();
                    assertThat(body).isNotNull();
                    assertThat(body.accessToken()).isNotBlank();
                    assertThat(body.refreshToken()).isNull();
                    assertThat(body.expiresIn()).isGreaterThan(0);
                    assertThat(body.tokenType()).isEqualTo("Bearer");
                });
    }

    @Test
    void serviceToken_shouldReturnForbiddenForRegularUser() {
        var userLogin = login("alice", "secret");

        restClient.post()
                .uri(AUTH_BASE_URL + "/service-token")
                .header(HttpHeaders.AUTHORIZATION, BEARER + jwt("analytics_user", List.of(USER_ROLE)))
                .exchange()
                .expectStatus().isForbidden();
    }

    @Test
    void clientCredentials_usesRegisteredClaimsAndIgnoresUnverifiedActor() {
        var token = restClient.post().uri(CLIENT_CREDENTIALS_URL)
                .headers(headers -> headers.setBasicAuth(SERVICE_CLIENT_ID, SERVICE_CLIENT_SECRET))
                .body(Map.of("clientId", "analytics-service", "audience", "auth-service",
                        "scope", "catalog:write", "actorSub", "admin"))
                .exchange()
                .expectStatus().isOk()
                .expectBody(TokenResponse.class)
                .returnResult().getResponseBody();
        assertThat(token).isNotNull();
        assertThat(token.refreshToken()).isNull();
        var jwt = jwtDecoder.decode(token.accessToken());
        assertThat(jwt.getSubject()).isEqualTo(SERVICE_CLIENT_ID);
        assertThat(jwt.getAudience()).containsExactly("gene-service");
        assertThat(jwt.getClaimAsString("scope")).isEqualTo("catalog:read");
        assertThat(jwt.hasClaim("act")).isFalse();
    }

    @Test
    void clientCredentials_rejectsHumanAndInvalidServiceCredentials() {
        var admin = login("admin", "admin123");
        restClient.post().uri(CLIENT_CREDENTIALS_URL)
                .headers(headers -> headers.setBearerAuth(admin.accessToken()))
                .exchange().expectStatus().isUnauthorized();
        restClient.post().uri(CLIENT_CREDENTIALS_URL)
                .headers(headers -> headers.setBasicAuth("admin", "admin123"))
                .exchange().expectStatus().isUnauthorized();
        restClient.post().uri(CLIENT_CREDENTIALS_URL)
                .headers(headers -> headers.setBasicAuth(SERVICE_CLIENT_ID, "wrong-secret"))
                .exchange().expectStatus().isUnauthorized();
    }

    @Test
    void clientCredentials_acceptsOnlyVerifiedAccessTokenAsActorProof() {
        var user = login("alice", "secret");
        var token = restClient.post().uri(CLIENT_CREDENTIALS_URL)
                .headers(headers -> headers.setBasicAuth(SERVICE_CLIENT_ID, SERVICE_CLIENT_SECRET))
                .body(new ClientCredentialsRequest(user.accessToken()))
                .exchange().expectStatus().isOk()
                .expectBody(TokenResponse.class)
                .returnResult().getResponseBody();
        assertThat(token).isNotNull();
        assertThat(jwtDecoder.decode(token.accessToken()).getClaimAsMap("act")).containsEntry("sub", "alice");

        for (var invalidProof : new String[]{token.accessToken(), "not-a-jwt"}) {
            restClient.post().uri(CLIENT_CREDENTIALS_URL)
                    .headers(headers -> headers.setBasicAuth(SERVICE_CLIENT_ID, SERVICE_CLIENT_SECRET))
                    .body(new ClientCredentialsRequest(invalidProof))
                    .exchange().expectStatus().isUnauthorized();
        }
    }

    private TokenResponse login(final String username, final String password) {
        var loginResult = restClient.post()
                .uri(AUTH_BASE_URL + "/login")
                .body(new LoginRequest(username, password))
                .exchange()
                .expectStatus().isOk()
                .expectBody(TokenResponse.class)
                .returnResult();

        var body = loginResult.getResponseBody();
        assertThat(body).isNotNull();
        return body;
    }

    private AppUser user(final String username, final String rawPassword, final String role) {
        return AppUser.builder()
                .username(username)
                .password(passwordEncoder.encode(rawPassword))
                .role(role)
                .status(UserStatus.ACTIVE)
                .build();
    }

    private static String jwt(String subject, List<String> roles) {
        return Jwts.builder().issuer(JWT_ISSUER).subject(subject)
                .audience().add(JWT_AUDIENCE).and()
                .issuedAt(new Date()).expiration(Date.from(Instant.now().plusSeconds(300)))
                .claim(TYPE.getClaim(), ACCESS_TOKEN.getValue())
                .claim(ROLES.getClaim(), roles)
                .signWith(Keys.hmacShaKeyFor(JWT_SECRET.getBytes(StandardCharsets.UTF_8)))
                .compact();
    }
}
