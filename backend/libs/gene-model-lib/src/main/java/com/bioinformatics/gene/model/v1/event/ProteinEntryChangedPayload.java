package com.bioinformatics.gene.model.v1.event;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record ProteinEntryChangedPayload(
        String accession,
        long revision,
        String entryName,
        Boolean reviewed,
        String proteinFullName,
        String geneNamePrimary,
        List<String> geneNameSynonyms,
        String organismName,
        Integer taxid,
        List<String> lineage,
        Integer length,
        Integer molecularWeight,
        Short evidenceLevel,
        List<String> keywords,
        List<String> goTermIds,
        List<String> featureTypes,
        List<String> crossReferenceSources
) {
}
