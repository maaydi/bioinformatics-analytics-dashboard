package com.bioinformatics.gene.model.v1;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * For nullable fields, absent or null means keep the stored value.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ProteinPublicationUpsert(
        Short refNumber,
        String pubmedId,
        String doi,
        String authors,
        String title,
        String journal
) {
}
