package com.bioinformatics.geneservice.providers.uniprotkb.uniprot.dto;

public record EntryAudit(
        String firstPublicDate,
        String lastAnnotationUpdateDate,
        String lastSequenceUpdateDate,
        int entryVersion,
        int sequenceVersion
) {
}

