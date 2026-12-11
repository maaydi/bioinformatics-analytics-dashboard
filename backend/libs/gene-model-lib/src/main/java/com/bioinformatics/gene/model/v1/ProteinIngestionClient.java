package com.bioinformatics.gene.model.v1;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.List;

@FeignClient(name = "${catalog.client.service-id:gene-service}", contextId = "proteinIngestionClient")
public interface ProteinIngestionClient {

    @PostMapping("/internal/v1/protein-ingestions/{ingestionId}/entries")
    IngestionChunkResult upsertChunk(
            @PathVariable("ingestionId") String ingestionId,
            @RequestParam("sourceType") String sourceType,
            @RequestBody List<ProteinEntryUpsert> entries
    );

    @PostMapping("/internal/v1/protein-ingestions/{ingestionId}/completion")
    IngestionCompletion completeIngestion(@PathVariable("ingestionId") String ingestionId);
}
