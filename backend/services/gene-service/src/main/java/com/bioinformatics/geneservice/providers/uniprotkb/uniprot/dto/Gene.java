package com.bioinformatics.geneservice.providers.uniprotkb.uniprot.dto;

import java.util.List;

public record Gene(GeneName geneName, List<GeneName> orfNames) {
}