package com.bioinformatics.geneservice.providers.uniprotkb.uniprot.dto;

import java.util.List;

public record Organism(
        String scientificName,
        String commonName,
        int taxonId,
        List<String> lineage
) {
}
