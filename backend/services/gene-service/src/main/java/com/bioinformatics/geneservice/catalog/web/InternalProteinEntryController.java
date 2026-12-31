package com.bioinformatics.geneservice.catalog.web;

import com.bioinformatics.gene.model.v1.GeneSearchRequest;
import com.bioinformatics.gene.model.v1.PageResponse;
import com.bioinformatics.gene.model.v1.ProteinDetailDto;
import com.bioinformatics.gene.model.v1.ProteinSummaryDto;
import com.bioinformatics.gene.model.v1.statistics.ProteinStatisticsRequest;
import com.bioinformatics.gene.model.v1.statistics.ProteinStatisticsResult;
import com.bioinformatics.geneservice.catalog.service.ProteinCatalogQueryService;
import com.bioinformatics.geneservice.catalog.service.ProteinStatisticsService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

/**
 * Internal read API of the catalog (ARCH-002 §3.3). The {@code /internal/**} security chain requires a service token
 * with the {@code catalog:read} scope.
 *
 * <p>It always reads the local catalog and ignores the {@code X-Data-Provider} header (F13).
 */
@RestController
@RequestMapping("/internal/v1/protein-entries")
@RequiredArgsConstructor
public class InternalProteinEntryController {

    private final ProteinCatalogQueryService queryService;
    private final ProteinStatisticsService statisticsService;

    @GetMapping("/{accession}")
    public ProteinDetailDto getProteinEntry(@PathVariable String accession) {
        return queryService.getByAccession(accession);
    }

    @PostMapping("/search")
    public PageResponse<ProteinSummaryDto> searchProteinEntries(@RequestBody @Valid GeneSearchRequest request) {
        return queryService.search(request);
    }

    /** Aggregates for the analytics refresh, filtered analytics and compare. Empty criteria cover the whole catalog. */
    @PostMapping("/statistics")
    public ProteinStatisticsResult getStatistics(@RequestBody @Valid ProteinStatisticsRequest request) {
        return statisticsService.compute(request);
    }
}
