package com.bioinformatics.geneservice.catalog.service;

import com.bioinformatics.gene.model.v1.ProteinEntryUpsert;
import com.bioinformatics.geneservice.catalog.entity.GoTerm;
import com.bioinformatics.geneservice.catalog.entity.Keyword;
import com.bioinformatics.geneservice.catalog.entity.ProteinEntry;
import com.bioinformatics.geneservice.catalog.repository.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Spring service that orchestrates the §3.2 merge workflow:
 * loads the existing entry (with all collections), delegates the merge decision
 * to the pure {@link ProteinMergePolicy}, and persists the result.
 *
 * <p>Transaction boundary: one transaction per entry merge. The caller
 * ({@code ProteinIngestionService}) is responsible for chunk-level locking
 * and batch coordination.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class ProteinMergeService {

    private final ProteinMergePolicy mergePolicy;
    private final ProteinEntryRepository proteinEntryRepository;
    private final KeywordRepository keywordRepository;
    private final GoTermRepository goTermRepository;
    private final CrossReferenceRepository crossReferenceRepository;
    private final ProteinCommentRepository proteinCommentRepository;
    private final ProteinPublicationRepository proteinPublicationRepository;
    private final GoEvidenceStore goEvidence;

    /**
     * Merges a single incoming upsert payload into the catalog.
     *
     * @param accession    the natural key identifying the entry
     * @param incoming     the upsert payload from the import pipeline
     * @param ingestionId  the ingestion batch identifier for traceability
     * @return the merge outcome (action, merged entity, new shared children)
     * @throws IllegalArgumentException if {@code incoming.accession()} does not match {@code accession}
     */
    @Transactional
    public MergeResult merge(String accession, ProteinEntryUpsert incoming, String ingestionId) {
        Objects.requireNonNull(accession, "accession must not be null");
        Objects.requireNonNull(incoming, "incoming must not be null");

        // Defensive: prevent silent natural-key overwrite via mergeScalars()
        if (!accession.equals(incoming.accession())) {
            throw new IllegalArgumentException(
                    "Accession mismatch: lookup key '%s' does not match incoming.accession() '%s'"
                            .formatted(accession, incoming.accession()));
        }

        log.debug("Merging entry accession={} ingestionId={}", accession, ingestionId);
        var existing = proteinEntryRepository.findByAccession(accession).orElse(null);
        if (existing != null) {
            loadTransientCollections(existing);
        }
        var result = mergePolicy.merge(existing, incoming);

        // Skip persistence for no-op outcomes (UNCHANGED / STALE)
        if (result.action() == MergeAction.UNCHANGED || result.action() == MergeAction.STALE) {
            log.debug("Merge no-op: accession={} action={}", accession, result.action());
            return result;
        }

        // Material change: increment revision and record ingestion traceability
        var entry = result.mergedEntry();
        entry.setRevision(entry.getRevision() + 1);
        entry.setLastIngestionId(ingestionId);

        result = persist(result);
        log.debug("Merge complete: accession={} action={} revision={}", accession, result.action(), entry.getRevision());
        return result;
    }

    private MergeResult persist(MergeResult result) {
        var entry = result.mergedEntry();
        // Repository lookups may flush the managed entry; don't leave transient shared links attached.
        if (!result.newKeywords().isEmpty()) {
            entry.getKeywords().removeAll(result.newKeywords());
        }
        if (!result.newGoTerms().isEmpty()) {
            entry.getGoTerms().removeAll(result.newGoTerms());
        }
        var newKeywords = linkKeywords(entry, result.newKeywords());
        var newGoTerms = linkGoTerms(entry, result.newGoTerms());
        proteinEntryRepository.save(entry);
        if (!entry.getGoEvidenceCodes().isEmpty()) {
            proteinEntryRepository.flush();
            goEvidence.save(List.of(entry));
        }
        persistTransientChildren(entry);
        return new MergeResult(result.action(), entry, newKeywords, newGoTerms);
    }

    private List<Keyword> linkKeywords(ProteinEntry entry, List<Keyword> candidates) {
        if (candidates.isEmpty()) {
            return List.of();
        }
        var names = candidates.stream().map(Keyword::getName).collect(Collectors.toSet());
        var existing = keywordRepository.findAllByNameIn(names).stream()
                .collect(Collectors.toMap(Keyword::getName, Function.identity()));

        var newKeywords = candidates.stream().filter(keyword -> !existing.containsKey(keyword.getName())).toList();
        if (!newKeywords.isEmpty()) {
            keywordRepository.saveAll(newKeywords);
        }
        for (var candidate : candidates) {
            entry.getKeywords().add(existing.getOrDefault(candidate.getName(), candidate));
        }
        return newKeywords;
    }

    private List<GoTerm> linkGoTerms(ProteinEntry entry, List<GoTerm> candidates) {
        if (candidates.isEmpty()) {
            return List.of();
        }
        var goIds = candidates.stream().map(GoTerm::getGoId).collect(Collectors.toSet());
        var existing = goTermRepository.findAllByGoIdIn(goIds).stream()
                .collect(Collectors.toMap(GoTerm::getGoId, Function.identity()));

        var newGoTerms = new ArrayList<GoTerm>();
        for (var candidate : candidates) {
            var stored = existing.get(candidate.getGoId());
            if (stored == null) {
                newGoTerms.add(candidate);
            } else {
                ProteinMergePolicy.mergeGoTermFields(stored, candidate.getAspect(), candidate.getDescription());
                entry.getGoTerms().add(stored);
            }
        }
        if (!newGoTerms.isEmpty()) {
            goTermRepository.saveAll(newGoTerms);
            entry.getGoTerms().addAll(newGoTerms);
        }
        return List.copyOf(newGoTerms);
    }

    private void persistTransientChildren(ProteinEntry entry) {
        var newXrefs = entry.getCrossReferences().stream()
                .filter(x -> x.getId() == null)
                .toList();
        if (!newXrefs.isEmpty()) {
            crossReferenceRepository.saveAll(newXrefs);
        }

        var newComments = entry.getComments().stream()
                .filter(c -> c.getId() == null)
                .toList();
        if (!newComments.isEmpty()) {
            proteinCommentRepository.saveAll(newComments);
        }

        var newPubs = entry.getPublications().stream()
                .filter(p -> p.getId() == null)
                .toList();
        if (!newPubs.isEmpty()) {
            proteinPublicationRepository.saveAll(newPubs);
        }
    }


    /**
     * Populates the transient collections (cross-references, comments, publications, GO evidence codes)
     * from their dedicated queries so the merge policy can match by natural key.
     */
    private void loadTransientCollections(ProteinEntry entry) {
        var proteinId = entry.getId();
        entry.setCrossReferences(new HashSet<>(crossReferenceRepository.findByProteinId(proteinId)));
        entry.setComments(new HashSet<>(proteinCommentRepository.findByProteinId(proteinId)));
        entry.setPublications(new HashSet<>(proteinPublicationRepository.findByProteinId(proteinId)));
        goEvidence.load(List.of(entry));
    }
}