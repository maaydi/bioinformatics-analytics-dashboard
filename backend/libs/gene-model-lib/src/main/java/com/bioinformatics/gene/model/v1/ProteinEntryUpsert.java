package com.bioinformatics.gene.model.v1;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Builder;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;

/**
 * Import write contract. For nullable fields, absent or null means keep the stored value;
 * null or empty collections do not clear stored data. Server-owned identifiers and timestamps are intentionally excluded.
 */
@Builder
@JsonIgnoreProperties(ignoreUnknown = true)
public record ProteinEntryUpsert(
        @NotBlank
        @Pattern(
                // UniProt accessions have 6 or 10 characters, such as P12345 and A0A024R161
                regexp = "[OPQ][0-9][A-Z0-9]{3}[0-9]|[A-NR-Z](?:[0-9][A-Z][A-Z0-9]{2}){1,2}[0-9]",
                message = "Invalid accession format"
        )
        @Size(max = 20)
        String accession,
        String entryName,
        Boolean reviewed,
        LocalDate integratedDate,
        LocalDate sequenceDate,
        LocalDate updatedDate,
        Short sequenceVersion,
        Short entryVersion,
        String proteinFullName,
        String proteinShortName,
        String proteinEcNumber,
        String geneNamePrimary,
        String[] geneNameSynonyms,
        String[] geneOrfNames,
        String[] geneOrderedLocus,
        String organismName,
        String organismCommonName,
        Integer taxid,
        String[] lineage,
        Integer length,
        Integer molecularWeight,
        String sequenceChecksum,
        String sequence,
        Short evidenceLevel,
        String metadataJsonb,
        List<String> keywords,
        @Valid Set<ProteinFeatureUpsert> features,
        @Valid Set<GoTermUpsert> goTerms,
        @Valid Set<CrossReferenceUpsert> crossReferences,
        @Valid Set<HostOrganismUpsert> hostOrganisms,
        @Valid Set<ProteinCommentUpsert> comments,
        @Valid Set<ProteinPublicationUpsert> publications
) {
}
