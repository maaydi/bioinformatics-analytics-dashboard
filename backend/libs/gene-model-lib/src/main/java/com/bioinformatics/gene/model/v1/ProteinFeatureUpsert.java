package com.bioinformatics.gene.model.v1;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

/**
 * For nullable fields, absent or null means keep the stored value.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ProteinFeatureUpsert(
        @NotBlank @Size(max = 30) String featureType,
        @Min(1) Integer startPos,
        @Min(1) Integer endPos,
        String note,
        String featureId,
        String evidence
) {
}
