package com.bioinformatics.common.config.jwt;

import org.springframework.security.oauth2.jose.jws.MacAlgorithm;

public final class JwtHmacAlgorithm {
    private JwtHmacAlgorithm() {
    }

    public static MacAlgorithm forKeyLength(int bytes) {
        if (bytes < 32) {
            throw new IllegalArgumentException("common.jwt.secret must be at least 32 bytes");
        }
        // Match the algorithm selected by auth-service's JJWT signer for this key length.
        return bytes >= 64 ? MacAlgorithm.HS512
                : bytes >= 48 ? MacAlgorithm.HS384 : MacAlgorithm.HS256;
    }
}
