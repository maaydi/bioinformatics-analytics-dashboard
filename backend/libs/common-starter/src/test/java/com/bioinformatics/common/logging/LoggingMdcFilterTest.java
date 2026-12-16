package com.bioinformatics.common.logging;

import com.bioinformatics.common.config.security.ServiceTokenAuthenticationToken;
import com.bioinformatics.shared.models.security.UserPrincipal;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.core.authority.AuthorityUtils.commaSeparatedStringToAuthorityList;

class LoggingMdcFilterTest {

    @AfterEach
    void clearContext() {
        MDC.clear();
        SecurityContextHolder.clearContext();
    }

    @Test
    void authenticatedUserPrincipalPopulatesMdcAndCleansUpAfterChain() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        new UserPrincipal("user-123", List.of("ROLE_USER"), "postgres"),
                        "N/A",
                        commaSeparatedStringToAuthorityList("ROLE_USER")));

        var request = new MockHttpServletRequest();
        var response = new MockHttpServletResponse();
        new LoggingMdcFilter("test-service").doFilter(request, response, (incoming, outgoing) -> {
            assertThat(MDC.get(LoggingMdcFilter.MDC_SERVICE_ID)).isEqualTo("test-service");
            assertThat(MDC.get(LoggingMdcFilter.MDC_USER_ID)).isEqualTo("user-123");
            assertThat(MDC.get(LoggingMdcFilter.MDC_ACTOR)).isEqualTo("user-123");
        });

        assertThat(MDC.get(LoggingMdcFilter.MDC_SERVICE_ID)).isNull();
        assertThat(MDC.get(LoggingMdcFilter.MDC_USER_ID)).isNull();
        assertThat(MDC.get(LoggingMdcFilter.MDC_ACTOR)).isNull();
    }

    @Test
    void anonymousRequestOnlyPopulatesServiceId() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(new AnonymousAuthenticationToken(
                "test-key", "anonymousUser", commaSeparatedStringToAuthorityList("ROLE_ANONYMOUS")));

        var request = new MockHttpServletRequest();
        var response = new MockHttpServletResponse();
        new LoggingMdcFilter("test-service").doFilter(request, response, (incoming, outgoing) -> {
            assertThat(MDC.get(LoggingMdcFilter.MDC_SERVICE_ID)).isEqualTo("test-service");
            assertThat(MDC.get(LoggingMdcFilter.MDC_USER_ID)).isNull();
            assertThat(MDC.get(LoggingMdcFilter.MDC_ACTOR)).isNull();
        });

        assertThat(MDC.get(LoggingMdcFilter.MDC_SERVICE_ID)).isNull();
        assertThat(MDC.get(LoggingMdcFilter.MDC_USER_ID)).isNull();
        assertThat(MDC.get(LoggingMdcFilter.MDC_ACTOR)).isNull();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = "initiating-admin")
    void serviceTokenDistinguishesTheActorFromTheServingService(String actor) throws Exception {
        var caller = "import-service";
        var jwt = Jwt.withTokenValue("service-jwt").header("alg", "HS256").subject(caller).build();
        SecurityContextHolder.getContext().setAuthentication(
                new ServiceTokenAuthenticationToken(jwt, caller, List.of("catalog:read"), actor, List.of()));

        var user = actor == null || actor.isEmpty() ? null : actor;
        new LoggingMdcFilter("gene-service").doFilter(
                new MockHttpServletRequest(), new MockHttpServletResponse(), (incoming, outgoing) -> {
                    assertThat(MDC.get(LoggingMdcFilter.MDC_SERVICE_ID)).isEqualTo("gene-service");
                    assertThat(MDC.get(LoggingMdcFilter.MDC_USER_ID)).isEqualTo(user);
                    assertThat(MDC.get(LoggingMdcFilter.MDC_ACTOR)).isEqualTo(user == null ? caller : user);
                });
        assertThat(MDC.get(LoggingMdcFilter.MDC_USER_ID)).isNull();
        assertThat(MDC.get(LoggingMdcFilter.MDC_ACTOR)).isNull();
    }

    @Test
    void nonUserPrincipalAuthenticationUsesAuthenticationName() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("legacy-user", "N/A", commaSeparatedStringToAuthorityList("ROLE_USER")));

        var request = new MockHttpServletRequest();
        var response = new MockHttpServletResponse();
        new LoggingMdcFilter("test-service").doFilter(request, response, (incoming, outgoing) -> {
            assertThat(MDC.get(LoggingMdcFilter.MDC_SERVICE_ID)).isEqualTo("test-service");
            assertThat(MDC.get(LoggingMdcFilter.MDC_USER_ID)).isEqualTo("legacy-user");
            assertThat(MDC.get(LoggingMdcFilter.MDC_ACTOR)).isEqualTo("legacy-user");
        });

        assertThat(MDC.get(LoggingMdcFilter.MDC_SERVICE_ID)).isNull();
        assertThat(MDC.get(LoggingMdcFilter.MDC_USER_ID)).isNull();
        assertThat(MDC.get(LoggingMdcFilter.MDC_ACTOR)).isNull();
    }

    @Test
    void chainFailureStillCleansUpMdc() {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        new UserPrincipal("user-123", List.of("ROLE_USER"), "postgres"),
                        "N/A",
                        commaSeparatedStringToAuthorityList("ROLE_USER")));

        var request = new MockHttpServletRequest();
        var response = new MockHttpServletResponse();
        try {
            new LoggingMdcFilter("test-service").doFilter(request, response, (incoming, outgoing) -> {
                throw new IllegalStateException("business failure");
            });
        } catch (Exception ignored) {
            // expected
        }

        assertThat(MDC.get(LoggingMdcFilter.MDC_SERVICE_ID)).isNull();
        assertThat(MDC.get(LoggingMdcFilter.MDC_USER_ID)).isNull();
        assertThat(MDC.get(LoggingMdcFilter.MDC_ACTOR)).isNull();
    }
}
