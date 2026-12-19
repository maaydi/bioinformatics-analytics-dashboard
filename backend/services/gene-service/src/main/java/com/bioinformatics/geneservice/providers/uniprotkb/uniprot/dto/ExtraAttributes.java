package com.bioinformatics.geneservice.providers.uniprotkb.uniprot.dto;

public record ExtraAttributes(
        CountByCommentType countByCommentType,
        CountByFeatureType countByFeatureType,
        String uniParcId
) {
}
