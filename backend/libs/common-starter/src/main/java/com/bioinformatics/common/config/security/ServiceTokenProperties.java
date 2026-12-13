package com.bioinformatics.common.config.security;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Configuration properties for interim service-to-service token minting.
 *
 * <p>When enabled, the common-starter mints HMAC-signed service tokens locally
 * and attaches them to outgoing Feign requests. This is an interim mechanism
 * (risk R8) that avoids a round-trip to auth-service for every S2S call.
 *
 * @param enabled                    master switch for the service-token feature
 * @param expirySeconds              token TTL in seconds (default 300 s / 5 min)
 * @param refreshBeforeExpirySeconds margin before expiry when the cached token is refreshed
 * @param defaultScope               space-delimited scope string applied to all minted tokens
 */
@ConfigurationProperties(prefix = "common.service-token")
public record ServiceTokenProperties(
        @DefaultValue("false") boolean enabled,
        @DefaultValue("300") long expirySeconds,
        @DefaultValue("30") long refreshBeforeExpirySeconds,
        @DefaultValue("catalog:read catalog:write") String defaultScope
) {
}

