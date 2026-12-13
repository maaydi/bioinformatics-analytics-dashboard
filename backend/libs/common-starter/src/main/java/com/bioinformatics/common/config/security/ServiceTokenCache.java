package com.bioinformatics.common.config.security;

import lombok.extern.slf4j.Slf4j;

import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory cache of minted service tokens, keyed by {@code clientId:audience:scope:actorSub}.
 *
 * <p>Tokens are cached until shortly before expiry (configurable margin) to avoid
 * re-minting on every Feign call. The cache is thread-safe and bounded by the
 * number of distinct (caller, target, scope, actor) combinations.
 */
@Slf4j
public class ServiceTokenCache {

    private final ServiceTokenMinter minter;
    private final long refreshBeforeExpirySeconds;
    private final ConcurrentHashMap<String, CachedToken> tokens = new ConcurrentHashMap<>();

    /**
     * @param minter                       token minter
     * @param refreshBeforeExpirySeconds   margin before expiry when the token is refreshed
     */
    public ServiceTokenCache(final ServiceTokenMinter minter, final long refreshBeforeExpirySeconds) {
        this.minter = minter;
        this.refreshBeforeExpirySeconds = refreshBeforeExpirySeconds;
    }

    /**
     * Returns a valid (non-expiring) token for the given parameters, minting a new one
     * if the cached token is absent or about to expire.
     *
     * @param clientId the calling service ID
     * @param audience the target service
     * @param scope    space-delimited scope string
     * @param actorSub optional originating user subject (may be null)
     * @return a valid JWT string
     */
    public String getToken(final String clientId, final String audience, final String scope, final String actorSub) {
        var key = buildKey(clientId, audience, scope, actorSub);
        var cached = tokens.get(key);

        if (cached != null && !cached.isExpiringSoon(refreshBeforeExpirySeconds)) {
            return cached.token();
        }

        var newToken = minter.mint(clientId, audience, scope, actorSub);
        var newCached = new CachedToken(newToken, Instant.now().plusSeconds(minter.expirySeconds()));
        tokens.put(key, newCached);
        log.debug("Cached new service token for key='{}'", key);
        return newToken;
    }

    /**
     * Removes all cached tokens (e.g. on secret rotation).
     */
    public void invalidateAll() {
        tokens.clear();
        log.info("Invalidated all cached service tokens");
    }

    private static String buildKey(final String clientId, final String audience,
                                   final String scope, final String actorSub) {
        return clientId + ":" + audience + ":" + scope + ":" + (actorSub == null ? "" : actorSub);
    }

    private record CachedToken(String token, Instant expiresAt) {
        boolean isExpiringSoon(long marginSeconds) {
            return Instant.now().plusSeconds(marginSeconds).isAfter(expiresAt);
        }
    }
}

