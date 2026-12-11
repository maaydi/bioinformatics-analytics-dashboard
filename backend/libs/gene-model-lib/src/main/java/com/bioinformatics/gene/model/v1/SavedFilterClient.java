package com.bioinformatics.gene.model.v1;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

@FeignClient(name = "${catalog.client.service-id:gene-service}", contextId = "savedFilterClient")
public interface SavedFilterClient {

    @GetMapping("/internal/v1/saved-filters/{id}")
    SavedFilter getSavedFilterById(@PathVariable("id") Long id);
}
