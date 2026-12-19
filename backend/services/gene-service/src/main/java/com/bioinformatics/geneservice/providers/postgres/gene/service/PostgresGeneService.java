package com.bioinformatics.geneservice.providers.postgres.gene.service;

import com.bioinformatics.common.exception.ResourceNotFoundException;
import com.bioinformatics.common.models.SearchRequestUtils;
import com.bioinformatics.common.providers.postgres.AbstractPostgresProvider;
import com.bioinformatics.gene.model.v1.GeneSearchRequest;
import com.bioinformatics.gene.model.v1.PageResponse;
import com.bioinformatics.gene.model.v1.ProteinDetailDto;
import com.bioinformatics.gene.model.v1.ProteinSummaryDto;
import com.bioinformatics.geneservice.catalog.mapper.GeneMapper;
import com.bioinformatics.geneservice.catalog.service.ProteinEntryService;
import com.bioinformatics.geneservice.catalog.specification.GeneSpecification;
import com.bioinformatics.geneservice.interfaces.gene.GeneService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Service for gene/protein operations.
 *
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class PostgresGeneService extends AbstractPostgresProvider implements GeneService {

    private final ProteinEntryService proteinService;
    private final GeneMapper mapper;

    /**
     * Returns a paginated, optionally sorted list of all proteins.
     *
     */
    @Override
    @Cacheable(value = "geneList", key = "#pageNumber + '-' + #size + '-' + #sort + '-' + #direction")
    @Transactional(readOnly = true)
    public PageResponse<ProteinSummaryDto> listGenes(int pageNumber, int size, String sort, String direction) {
        var direct = Sort.Direction.fromString(direction);
        var pageable = PageRequest.of(pageNumber, size, direct, sort);
        log.info("Retrieving all protein entries for page: {}", pageable.getPageNumber());
        var page = proteinService.findAll(pageable);
        var genes = page.getContent().stream().map(mapper::toSummary).toList();
        return new PageResponse<>(genes, page.getNumber(), page.getSize(), page.getTotalElements(), page.getTotalPages());
    }

    /**
     * Returns a paginated filtered result set.
     *
     */
    @Override
    @Cacheable(value = "geneSearch", key = "#request.toString()")
    @Transactional(readOnly = true)
    public PageResponse<ProteinSummaryDto> searchGenes(GeneSearchRequest request) {
        log.info("Searching for protein entries for filters: {}", request);
        var page = SearchRequestUtils.getRequestPage(request, SORT_WHITELIST, "id");
        var spec = GeneSpecification.fromRequest(request);
        var result = proteinService.findAll(spec, page);
        var genes = result.getContent().stream().map(mapper::toSummary).toList();
        return new PageResponse<>(genes, result.getNumber(), result.getSize(), result.getTotalElements(), result.getTotalPages());

    }

    /**
     * Returns the full detail of a single protein entry.
     *
     * @throws ResourceNotFoundException if not found
     */
    @Override
    @Transactional(readOnly = true)
    @Cacheable(value = "geneDetail", key = "#accession", cacheManager = "redisNonFinalAndRecordCacheManager")
    public ProteinDetailDto getGeneByAccession(String accession) {
        log.info("Retrieving protein entry by id: {}", accession);
        var gene = proteinService.findAdditionalDetails(accession).orElseThrow(() -> ResourceNotFoundException.forProtein(accession));
        return mapper.toDetail(gene);

    }

    @Override
    public long count(GeneSearchRequest request) {
        var spec = GeneSpecification.fromRequest(request);
        return proteinService.count(spec);

    }
}