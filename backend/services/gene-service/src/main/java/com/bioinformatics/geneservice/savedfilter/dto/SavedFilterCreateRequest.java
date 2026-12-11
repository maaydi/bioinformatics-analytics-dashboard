package com.bioinformatics.geneservice.savedfilter.dto;

import com.bioinformatics.gene.model.v1.GeneSearchRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record SavedFilterCreateRequest(@NotBlank @Size(max = 100) String name,
                                       @NotNull @Valid GeneSearchRequest filterJson) {
}
