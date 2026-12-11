package com.bioinformatics.gene.model.v1;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

@FeignClient(name = "${catalog.client.service-id:gene-service}", contextId = "proteinEntryClient")
public interface ProteinEntryClient {

    @GetMapping("/internal/v1/protein-entries/{accession}")
    ProteinDetailDto getProteinEntry(@PathVariable("accession") String accession);

    @PostMapping("/internal/v1/protein-entries/search")
    PageResponse<ProteinSummaryDto> searchProteinEntries(@RequestBody GeneSearchRequest request);
}
