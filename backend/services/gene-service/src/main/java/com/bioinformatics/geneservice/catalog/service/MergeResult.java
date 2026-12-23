package com.bioinformatics.geneservice.catalog.service;

import com.bioinformatics.geneservice.catalog.entity.GoTerm;
import com.bioinformatics.geneservice.catalog.entity.Keyword;
import com.bioinformatics.geneservice.catalog.entity.ProteinEntry;

import java.util.List;

/**
 * Immutable result of applying the §3.2 merge policy to a single protein entry.
 *
 * <p>For {@link MergeAction#CREATED} the {@code mergedEntry} is a fully populated new entity
 * (no ID) and all child collections are the incoming ones.
 *
 * <p>For {@link MergeAction#UPDATED} the {@code mergedEntry} is the existing entity with
 * changed scalar fields overwritten and child collections merged additively.
 *
 * <p>For {@link MergeAction#UNCHANGED} and {@link MergeAction#STALE} the {@code mergedEntry}
 * is the existing entity with no modifications.
 *
 * @param action      the merge outcome
 * @param mergedEntry the resulting entity (new or existing)
 * @param newKeywords keyword links to resolve by name (only newly inserted rows after persistence)
 * @param newGoTerms  GO term links to resolve by GO ID (only newly inserted rows after persistence)
 */
public record MergeResult(
        MergeAction action,
        ProteinEntry mergedEntry,
        List<Keyword> newKeywords,
        List<GoTerm> newGoTerms
) {

    public static MergeResult created(ProteinEntry entry, List<Keyword> newKeywords, List<GoTerm> newGoTerms) {
        return new MergeResult(MergeAction.CREATED, entry, newKeywords, newGoTerms);
    }

    public static MergeResult updated(ProteinEntry entry, List<Keyword> newKeywords, List<GoTerm> newGoTerms) {
        return new MergeResult(MergeAction.UPDATED, entry, newKeywords, newGoTerms);
    }

    public static MergeResult unchanged(ProteinEntry entry) {
        return new MergeResult(MergeAction.UNCHANGED, entry, List.of(), List.of());
    }

    public static MergeResult stale(ProteinEntry entry) {
        return new MergeResult(MergeAction.STALE, entry, List.of(), List.of());
    }
}