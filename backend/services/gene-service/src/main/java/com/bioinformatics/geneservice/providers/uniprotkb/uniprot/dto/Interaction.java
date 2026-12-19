package com.bioinformatics.geneservice.providers.uniprotkb.uniprot.dto;

public record Interaction(
        Interactant interactantOne,
        Interactant interactantTwo,
        int numberOfExperiments,
        boolean organismDiffer
) {
}
