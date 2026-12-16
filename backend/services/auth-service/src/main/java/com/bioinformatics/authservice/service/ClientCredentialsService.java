package com.bioinformatics.authservice.service;

import com.bioinformatics.authservice.config.ApplicationProperties;
import com.bioinformatics.authservice.config.ServiceClientProperties;
import com.bioinformatics.authservice.dto.TokenResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import static com.bioinformatics.shared.models.security.AppClaims.TYPE;
import static com.bioinformatics.shared.models.security.TypeClaimValue.ACCESS_TOKEN;

@Service
@RequiredArgsConstructor
public class ClientCredentialsService {
    private final ServiceClientProperties registry;
    private final ApplicationProperties properties;
    private final JwtService jwtService;
    private final JwtDecoder jwtDecoder;

    public TokenResponse issue(String clientId, String actorToken) {
        var client = registry.clients().get(clientId);
        if (client == null) {
            throw new BadCredentialsException("Unknown service client");
        }
        var token = jwtService.generateClientCredentialsToken(
                clientId, client.audience(), String.join(" ", client.scopes()), resolveActor(actorToken));
        return TokenResponse.serviceBearer(token, properties.jwt().serviceTokenExpirySeconds());
    }

    private String resolveActor(String actorToken) {
        if (actorToken == null) {
            return null;
        }
        if (StringUtils.hasText(actorToken)) {
            try {
                var actor = jwtDecoder.decode(actorToken);
                if (ACCESS_TOKEN.getValue().equals(actor.getClaimAsString(TYPE.getClaim()))) {
                    return actor.getSubject();
                }
            } catch (JwtException _) {
                throw new BadCredentialsException("Invalid actor access token");
            }
        }
        throw new BadCredentialsException("Invalid actor access token");
    }
}
