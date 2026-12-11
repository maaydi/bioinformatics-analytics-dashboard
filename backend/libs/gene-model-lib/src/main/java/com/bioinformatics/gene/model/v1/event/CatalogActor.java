package com.bioinformatics.gene.model.v1.event;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record CatalogActor(String identity, String type, String sourceService) {
}
