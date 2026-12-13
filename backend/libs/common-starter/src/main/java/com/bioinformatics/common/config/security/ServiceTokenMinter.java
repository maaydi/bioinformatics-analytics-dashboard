package com.bioinformatics.common.config.security;

import com.bioinformatics.shared.models.security.AppClaims;
import com.bioinformatics.shared.models.security.TypeClaimValue;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import lombok.extern.slf4j.Slf4j;

import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.Map;
import java.util.UUID;

/**
 * Mints HMAC-signed service tokens locally (interim mechanism, risk R8).
 *
 * <p>Produces tokens with the same claim structure as auth-service's
 * {@code /client-credentials} endpoint:
 * <ul>
 *   <li>{@code sub} — calling service ID
 *   <li>{@code aud} — target service
 *   <li>{@code type} — {@code service}
 *   <li>{@code scope} — space-delimited scope string
 *   <li>{@code act} — optional RFC 8693 actor claim
 * </ul>
 *
 * <p>Uses the shared HMAC secret so that tokens are verifiable by any service
 * that has the same {@code common.jwt.secret}.
 */
@Slf4j
public class ServiceTokenMinter {

    private final byte[] secret;
    private final String issuer;
    private final long expirySeconds;

    /**
     * @param secret        shared HMAC signing secret (UTF-8 bytes)
     * @param issuer        JWT issuer claim value
     * @param expirySeconds token TTL in seconds
     */
    public ServiceTokenMinter(final String secret, final String issuer, final long expirySeconds) {
        this.secret = secret.getBytes(StandardCharsets.UTF_8);
        this.issuer = issuer;
        this.expirySeconds = expirySeconds;
    }

    /**
     * @return the token TTL in seconds
     */
    public long expirySeconds() {
        return expirySeconds;
    }

    /**
     * Mints a service token for the given caller → target pair.
     *
     * @param clientId the calling service ID (e.g. {@code import-service})
     * @param audience the target service (e.g. {@code gene-service})
     * @param scope    space-delimited scope string
     * @param actorSub optional originating user subject (may be null)
     * @return compact serialized JWT
     */
    public String mint(final String clientId, final String audience, final String scope, final String actorSub) {
        var now = new Date();
        var builder = new JWTClaimsSet.Builder()
                .subject(clientId)
                .audience(audience)
                .issuer(issuer)
                .issueTime(now)
                .expirationTime(new Date(now.getTime() + expirySeconds * 1_000))
                .jwtID(UUID.randomUUID().toString())
                .claim(AppClaims.TYPE.getClaim(), TypeClaimValue.SERVICE_TOKEN.getValue())
                .claim(AppClaims.SCOPE.getClaim(), scope);

        if (actorSub != null && !actorSub.isBlank()) {
            builder.claim(AppClaims.ACTOR.getClaim(), Map.of("sub", actorSub));
        }

        var signedJWT = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), builder.build());
        try {
            signedJWT.sign(new MACSigner(buildKeyBytes()));
        } catch (JOSEException e) {
            throw new RuntimeException("Failed to sign JWT", e);
        }
        log.debug("Minted service token: sub='{}', aud='{}', scope='{}', actorSub='{}'",
                clientId, audience, scope, actorSub);
        return signedJWT.serialize();
    }

    private byte[] buildKeyBytes() {
        var keyBytes = secret;
        if (keyBytes.length < 32) {
            var padded = new byte[32];
            System.arraycopy(keyBytes, 0, padded, 0, keyBytes.length);
            keyBytes = padded;
        }
        return keyBytes;
    }
}