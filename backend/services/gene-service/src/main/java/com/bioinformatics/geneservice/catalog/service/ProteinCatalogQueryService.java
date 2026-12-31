package com.bioinformatics.geneservice.catalog.service;

import com.bioinformatics.common.exception.ResourceNotFoundException;
import com.bioinformatics.common.models.SearchRequestUtils;
import com.bioinformatics.gene.model.v1.GeneSearchRequest;
import com.bioinformatics.gene.model.v1.PageResponse;
import com.bioinformatics.gene.model.v1.ProteinDetailDto;
import com.bioinformatics.gene.model.v1.ProteinSummaryDto;
import com.bioinformatics.geneservice.catalog.mapper.GeneMapper;
import com.bioinformatics.geneservice.catalog.specification.GeneSpecification;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import static com.bioinformatics.geneservice.interfaces.gene.GeneService.SORT_WHITELIST;

/**
 * Reads the local catalog without a cache. The internal API uses it directly, because cached results are only cleared
 * after an import and would hide the chunks of a running one. The public API adds its cache on top.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ProteinCatalogQueryService {

    private final ProteinEntryService proteinService;
    private final GeneMapper mapper;

    /**
     * @throws ResourceNotFoundException if the catalog does not have the accession
     */
    public ProteinDetailDto getByAccession(String accession) {
        return proteinService.findAdditionalDetails(accession)
                .map(mapper::toDetail)
                .orElseThrow(() -> ResourceNotFoundException.forProtein(accession));
    }

    public PageResponse<ProteinSummaryDto> search(GeneSearchRequest request) {
        var pageable = SearchRequestUtils.getRequestPage(request, SORT_WHITELIST, "id");
        var result = proteinService.findAll(GeneSpecification.fromRequest(request), pageable);
        return new PageResponse<>(result.getContent().stream().map(mapper::toSummary).toList(),
                result.getNumber(), result.getSize(), result.getTotalElements(), result.getTotalPages());
    }
}
