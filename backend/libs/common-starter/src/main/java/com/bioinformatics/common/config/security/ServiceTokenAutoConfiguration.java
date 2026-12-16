package com.bioinformatics.common.config.security;

import com.bioinformatics.common.config.CommonProperties;
import feign.RequestInterceptor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

/**
 * Auto-configuration for interim service-to-service token minting and Feign attachment.
 *
 * <p>Active when {@code common.service-token.enabled=true} and the shared JWT secret
 * is configured. Registers:
 * <ul>
 *   <li>{@link ServiceTokenMinter} — HMAC token minting
 *   <li>{@link ServiceTokenCache} — in-memory token cache with expiry
 *   <li>{@link ServiceTokenRequestInterceptor} — Feign interceptor that attaches the token
 * </ul>
 *
 * <p>This is an interim mechanism (risk R8). The preferred path is auth-service
 * client-credentials tokens; this local minting avoids a round-trip per S2S call.
 */
@AutoConfiguration
@ConditionalOnClass({RequestInterceptor.class, CommonProperties.class})
@ConditionalOnProperty(prefix = "common.service-token", name = "enabled", havingValue = "true")
@ConditionalOnProperty(prefix = "common.jwt", name = "secret")
@EnableConfigurationProperties({ServiceTokenProperties.class, CommonProperties.class})
@Slf4j
public class ServiceTokenAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public ServiceTokenMinter serviceTokenMinter(final CommonProperties commonProperties,
                                                 final ServiceTokenProperties serviceTokenProperties) {
        log.info("Initializing interim service-token minter: issuer='{}', expiry={}s",
                commonProperties.jwt().issuer(), serviceTokenProperties.expirySeconds());
        return new ServiceTokenMinter(
                commonProperties.jwt().secret(),
                commonProperties.jwt().issuer(),
                serviceTokenProperties.expirySeconds());
    }

    @Bean
    @ConditionalOnMissingBean
    public ServiceTokenCache serviceTokenCache(final ServiceTokenMinter minter,
                                               final ServiceTokenProperties properties) {
        return new ServiceTokenCache(minter, properties.refreshBeforeExpirySeconds());
    }

    @Bean
    @ConditionalOnMissingBean
    public ServiceTokenRequestInterceptor serviceTokenRequestInterceptor(
            final ServiceTokenCache tokenCache,
            final ServiceTokenProperties properties,
            @Value("${spring.application.name:unknown-service}") String applicationName) {
        log.info("Registering service-token Feign interceptor: callingService='{}', defaultScope='{}'",
                applicationName, properties.defaultScope());
        return new ServiceTokenRequestInterceptor(tokenCache, applicationName, properties.defaultScope());
    }
}

