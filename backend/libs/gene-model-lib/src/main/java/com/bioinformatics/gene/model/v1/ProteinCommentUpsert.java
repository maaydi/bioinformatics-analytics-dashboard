package com.bioinformatics.gene.model.v1;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@JsonIgnoreProperties(ignoreUnknown = true)
public record ProteinCommentUpsert(
        @NotBlank @Size(max = 50) String commentType,
        @NotBlank String text
) {
}
