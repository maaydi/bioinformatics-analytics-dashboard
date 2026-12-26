package com.bioinformatics.geneservice.catalog.entity;

import com.bioinformatics.gene.model.v1.event.ProteinEntryChangedPayload;

import java.util.List;

/**
 * Builds the §3.4 post-merge state snapshot for {@code catalog.protein-entry.changed.v1}
 * from a persisted {@link ProteinEntry}. Analytics-relevant fields only — the raw
 * sequence is deliberately excluded (length and mass only).
 */
public final class ProteinEntryChangedPayloadFactory {

    private ProteinEntryChangedPayloadFactory() {
    }

    public static ProteinEntryChangedPayload from(ProteinEntry entry) {
        return new ProteinEntryChangedPayload(
                entry.getAccession(),
                entry.getRevision(),
                entry.getEntryName(),
                entry.getReviewed(),
                entry.getProteinFullName(),
                entry.getGeneNamePrimary(),
                toList(entry.getGeneNameSynonyms()),
                entry.getOrganismName(),
                entry.getTaxid(),
                toList(entry.getLineage()),
                entry.getLength(),
                entry.getMolecularWeight(),
                entry.getEvidenceLevel(),
                entry.getKeywords().stream().map(Keyword::getName).sorted().toList(),
                entry.getGoTerms().stream().map(GoTerm::getGoId).sorted().toList(),
                entry.getFeatures().stream().map(ProteinFeature::getFeatureType).sorted().toList(),
                entry.getCrossReferences().stream().map(CrossReference::getSource).sorted().toList());
    }

    private static List<String> toList(String[] values) {
        return values == null ? List.of() : List.of(values);
    }
}
