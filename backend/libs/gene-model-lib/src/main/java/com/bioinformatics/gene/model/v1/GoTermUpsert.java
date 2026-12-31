package com.bioinformatics.gene.model.v1;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * For nullable fields, absent or null means keep the stored value.
 *
 * @param evidenceCode GO evidence code of this protein for the term, such as {@code IEA}. The other fields
 *                     belong to the term, which all proteins share.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record GoTermUpsert(
        @NotBlank String goId,
        Character aspect,
        String description,
        @Size(min = 1, max = 10) String evidenceCode
) {
}
