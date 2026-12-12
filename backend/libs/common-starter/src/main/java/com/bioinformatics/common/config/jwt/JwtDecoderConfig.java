package com.bioinformatics.common.config.jwt;

import com.bioinformatics.common.config.CommonProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;

import static com.bioinformatics.common.config.security.JwtClaimUtils.roles;
import static com.bioinformatics.shared.models.security.AppClaims.TYPE;
import static com.bioinformatics.shared.models.security.TypeClaimValue.ACCESS_TOKEN;

/**
 * Configures a {@link JwtDecoder} that validates incoming tokens using the
 * shared HMAC secret distributed by the Config Server.
 *
 * <p>Services that need a different validation strategy (for example RS256 public-key validation)
 * can define their own {@code JwtDecoder} bean; this bean backs off through
 * {@link ConditionalOnMissingBean}.
 */
@AutoConfiguration(beforeName = "org.springframework.boot.security.oauth2.server.resource.autoconfigure.servlet.OAuth2ResourceServerAutoConfiguration")
@RequiredArgsConstructor
@ConditionalOnClass(JwtDecoder.class)
@ConditionalOnProperty(prefix = "common", name = "enabled", havingValue = "true", matchIfMissing = true)
@ConditionalOnProperty(prefix = "common.jwt", name = "secret")
@EnableConfigurationProperties(CommonProperties.class)
@Import(JwtContext.class)
@Slf4j
public class JwtDecoderConfig {

    private final CommonProperties commonProperties;

    @Bean
    @ConditionalOnMissingBean(JwtDecoder.class)
    public JwtDecoder jwtDecoder() {
        var settings = commonProperties.jwt();
        var secret = settings.secret().getBytes(StandardCharsets.UTF_8);
        if (secret.length < 32) {
            throw new IllegalArgumentException("common.jwt.secret must be at least 32 bytes");
        }
        // Match the algorithm selected by auth-service's JJWT signer for this key length.
        var algorithm = secret.length >= 64 ? MacAlgorithm.HS512
                : secret.length >= 48 ? MacAlgorithm.HS384 : MacAlgorithm.HS256;
        var secretKey = new SecretKeySpec(secret, "HmacSHA" + algorithm.getName().substring(2));
        log.info("Creating default JWT decoder using {} validation for issuer '{}' and audience '{}'",
                algorithm.getName(), settings.issuer(), settings.audience());
        var decoder = NimbusJwtDecoder.withSecretKey(secretKey)
                .macAlgorithm(algorithm)
                .build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(settings.issuer()),
                audienceValidator(settings.audience()),
                userAccessTokenValidator()));
        return decoder;
    }

    private static OAuth2TokenValidator<Jwt> audienceValidator(String expectedAudience) {
        return jwt -> {
            var audiences = jwt.getAudience();
            return audiences != null && audiences.contains(expectedAudience)
                    ? OAuth2TokenValidatorResult.success()
                    : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "Invalid JWT audience", null));
        };
    }

    private static OAuth2TokenValidator<Jwt> userAccessTokenValidator() {
        return jwt -> ACCESS_TOKEN.getValue().equals(jwt.getClaimAsString(TYPE.getClaim()))
                && jwt.getExpiresAt() != null
                && jwt.getSubject() != null
                && !jwt.getSubject().isBlank()
                && !roles(jwt).isEmpty()
                ? OAuth2TokenValidatorResult.success()
                : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "Invalid user access token", null));
    }
}
