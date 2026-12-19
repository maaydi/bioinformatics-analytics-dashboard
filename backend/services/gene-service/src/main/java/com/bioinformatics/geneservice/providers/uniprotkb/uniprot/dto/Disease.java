package com.bioinformatics.geneservice.providers.uniprotkb.uniprot.dto;

import java.util.List;

public record Disease(
        String diseaseId,
        String diseaseAccession,
        String acronym,
        String description,
        DiseaseCrossReference diseaseCrossReference,
        List<Evidence> evidences
) {
}
