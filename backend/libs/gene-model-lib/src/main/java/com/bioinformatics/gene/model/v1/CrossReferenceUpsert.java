package com.bioinformatics.gene.model.v1;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * For nullable fields, absent or null means keep the stored value.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record CrossReferenceUpsert(
        @NotBlank @Size(max = 30) String source,
        @NotBlank @Size(max = 100) String identifier,
        String secondaryId,
        String tertiaryInfo
) {
}
