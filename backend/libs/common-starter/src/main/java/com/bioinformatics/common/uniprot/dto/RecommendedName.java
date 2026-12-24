package com.bioinformatics.common.uniprot.dto;

import java.util.List;

public record RecommendedName(FullName fullName, List<FullName> shortNames, List<FullName> ecNumbers) {
}
