package com.bioinformatics.gene.model.v1;

import com.bioinformatics.gene.model.v1.statistics.ProteinStatisticsRequest;
import com.bioinformatics.gene.model.v1.statistics.ProteinStatisticsResult;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

@FeignClient(name = "${catalog.client.service-id:gene-service}", contextId = "proteinStatisticsClient")
public interface ProteinStatisticsClient {

    @PostMapping("/internal/v1/protein-entries/statistics")
    ProteinStatisticsResult getStatistics(@RequestBody ProteinStatisticsRequest request);
}
