package com.bioinformatics.gene.model.v1;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.time.Instant;

@JsonIgnoreProperties(ignoreUnknown = true)
public record SavedFilter(long id, String name, GeneSearchRequest filterJson, Instant createdAt) {
}
