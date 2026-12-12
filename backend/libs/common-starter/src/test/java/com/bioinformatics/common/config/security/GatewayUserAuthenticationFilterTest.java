package com.bioinformatics.common.config.security;

import jakarta.servlet.ServletException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;

import java.io.IOException;

import static com.bioinformatics.shared.models.security.Constants.USER_ID_HEADER;
import static com.bioinformatics.shared.models.security.Constants.USER_ROLE_HEADER;
import static org.assertj.core.api.Assertions.assertThat;

class GatewayUserAuthenticationFilterTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(FilterConfiguration.class);

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void headerAuthenticationIsDisabledWhenPropertyIsMissingOrFalse() {
        contextRunner.run(context -> assertThat(context).doesNotHaveBean(GatewayUserAuthenticationFilter.class));
        contextRunner.withPropertyValues("app.security.header-auth.enabled=false")
                .run(context -> assertThat(context).doesNotHaveBean(GatewayUserAuthenticationFilter.class));
    }

    @Test
    void headerAuthenticationFilterIsAvailableWhenExplicitlyEnabled() {
        contextRunner.withPropertyValues("app.security.header-auth.enabled=true")
                .run(context -> assertThat(context).hasSingleBean(GatewayUserAuthenticationFilter.class));
    }

    @Test
    void doesNotOverrideExistingBearerAuthentication() throws ServletException, IOException {
        var bearerAuthentication = UsernamePasswordAuthenticationToken.authenticated(
                "jwt-user", null, AuthorityUtils.createAuthorityList("ROLE_USER"));
        SecurityContextHolder.getContext().setAuthentication(bearerAuthentication);
        var request = new MockHttpServletRequest();
        request.addHeader(USER_ID_HEADER, "spoofed-admin");
        request.addHeader(USER_ROLE_HEADER, "ADMIN");

        new GatewayUserAuthenticationFilter().doFilter(request, new MockHttpServletResponse(), new MockFilterChain());

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isSameAs(bearerAuthentication);
    }

    @Configuration(proxyBeanMethods = false)
    @Import(GatewayUserAuthenticationFilter.class)
    static class FilterConfiguration {
    }
}