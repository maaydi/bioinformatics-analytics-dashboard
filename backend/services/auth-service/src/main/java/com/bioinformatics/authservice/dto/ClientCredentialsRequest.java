package com.bioinformatics.authservice.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.io.Serializable;

/**
 * Request body for the client-credentials token endpoint.
 *
 * <p>Used by services to obtain short-lived service tokens for service-to-service
 * communication. The {@code clientId} identifies the calling service, {@code audience}
 * is the target service, and {@code scope} restricts the granted permissions.
 *
 * @param clientId the calling service identifier (e.g. {@code import-service})
 * @param audience the target service the token is intended for (e.g. {@code gene-service})
 * @param scope    space-delimited scope string (e.g. {@code catalog:read catalog:write})
 * @param actorSub optional originating user subject (RFC 8693 actor claim) when the call
 *                 is made on behalf of a user
 */
public record ClientCredentialsRequest(
        @NotBlank @Size(max = 128) String clientId,
        @NotBlank @Size(max = 128) String audience,
        @NotBlank @Size(max = 512) String scope,
        @Size(max = 256) String actorSub
) implements Serializable {
}

