package com.bioinformatics.authservice.dto;

import jakarta.validation.constraints.Size;

/**
 * Optional user access token proving the originating user for the actor claim.
 */
public record ClientCredentialsRequest(@Size(max = 8192) String actorToken) {
    @Override
    public String toString() {
        return "ClientCredentialsRequest[actorToken=REDACTED]";
    }
}

