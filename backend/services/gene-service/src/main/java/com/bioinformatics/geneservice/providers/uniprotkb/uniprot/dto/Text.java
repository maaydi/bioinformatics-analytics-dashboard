package com.bioinformatics.geneservice.providers.uniprotkb.uniprot.dto;

import java.util.List;

public record Text(List<Evidence> evidences, String value) {
}