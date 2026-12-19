package com.bioinformatics.geneservice.providers.uniprotkb.uniprot.dto;

import java.util.List;

public record GeneName(List<Evidence> evidences, String value) {
}
