package com.bioinformatics.geneservice.providers.uniprotkb.uniprot.dto;

import java.util.List;

public record Topology(List<Evidence> evidences, String value, String id) {
}
