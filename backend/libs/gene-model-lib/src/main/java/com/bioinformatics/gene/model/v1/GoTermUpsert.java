package com.bioinformatics.gene.model.v1;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.NotBlank;

/**
 * For nullable fields, absent or null means keep the stored value.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record GoTermUpsert(
        @NotBlank String goId,
        Character aspect,
        String description
) {
}
