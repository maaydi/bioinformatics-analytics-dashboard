package com.bioinformatics.geneservice.catalog.mapper;

import com.bioinformatics.gene.model.v1.GoTermDto;
import com.bioinformatics.gene.model.v1.ProteinDetailDto;
import com.bioinformatics.gene.model.v1.ProteinSummaryDto;
import com.bioinformatics.geneservice.catalog.entity.GoTerm;
import com.bioinformatics.geneservice.catalog.entity.Keyword;
import com.bioinformatics.geneservice.catalog.entity.ProteinEntry;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.Named;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * MapStruct mapper used to project {@link ProteinEntry} persistence entities to API-facing DTOs.
 *
 * <p>This layer ensures the REST API never exposes JPA entities directly and keeps the transformation
 * logic in one explicit place. The keyword conversion helper is intentionally simple and deterministic.
 */
@Mapper(componentModel = "spring")
public interface GeneMapper {

    @Mapping(target = "keywords", source = "keywords", qualifiedByName = "keywordsToNames")
    ProteinSummaryDto toSummary(ProteinEntry entity);

    @Mapping(target = "keywords", source = "keywords", qualifiedByName = "keywordsToNames")
    @Mapping(target = "goTerms", source = "entity", qualifiedByName = "goTermsWithEvidence")
    ProteinDetailDto toDetail(ProteinEntry entity);

    @Mapping(target = "evidenceCode", ignore = true)
    GoTermDto toGoTermDto(GoTerm goTerm);

    @Named("goTermsWithEvidence")
    default Set<GoTermDto> goTermsWithEvidence(ProteinEntry entity) {
        if (entity.getGoTerms() == null) return Set.of();
        var codes = entity.getGoEvidenceCodes() == null ? Map.<String, String>of() : entity.getGoEvidenceCodes();
        return entity.getGoTerms().stream()
                .map(term -> GoTermDto.builder()
                        .id(term.getId())
                        .goId(term.getGoId())
                        .aspect(term.getAspect())
                        .description(term.getDescription())
                        .evidenceCode(codes.get(term.getGoId()))
                        .build())
                .collect(Collectors.toSet());
    }

    @Named("keywordsToNames")
    static List<String> keywordsToNames(List<Keyword> keywords) {
        if (keywords == null) return List.of();
        return keywords.stream().map(Keyword::getName).toList();
    }

}

