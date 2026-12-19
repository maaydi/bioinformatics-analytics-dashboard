package com.bioinformatics.geneservice.providers.uniprotkb.uniprot.dto;

import java.util.List;

public record AlternativeSequence(String originalSequence, List<String> alternativeSequences) {
}
