package com.bioinformatics.geneservice.catalog.service;

import com.bioinformatics.common.correlation.CorrelationContext;
import com.bioinformatics.gene.model.v1.IngestionChunkResult;
import com.bioinformatics.gene.model.v1.ProteinEntryUpsert;
import com.bioinformatics.geneservice.catalog.entity.*;
import com.bioinformatics.geneservice.catalog.repository.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Chunk-level ingestion for the internal catalog API (ARCH-002 §3.2, §3.3, task 4.5).
 *
 * <p>One transaction per chunk, in this order:
 * <ol>
 *   <li>Register the ingestion ledger row on the first chunk (idempotent).</li>
 *   <li>Lock existing entries {@code SELECT … FOR UPDATE} ordered by accession
 *       (deadlock-free for concurrent chunks on overlapping accessions) and
 *       batch-load their child collections (no N+1).</li>
 *   <li>Merge each item with the pure {@link ProteinMergePolicy}; invalid items
 *       are rejected individually and do not abort the chunk.</li>
 *   <li>Batch-write the material changes (entries, shared keywords/GO terms,
 *       transient children) and write one outbox row per changed entry via a
 *       JDBC batch ({@link CatalogOutboxWriter}).</li>
 *   <li>Accumulate chunk counters into the ledger row and return them.</li>
 * </ol>
 *
 * <p>Idempotency is by construction (§3.2): re-applying the same chunk is a
 * no-op, so chunk retries and job restarts are safe. A rollback discards the
 * entry writes, outbox rows and counter updates together.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class ProteinIngestionService {

    /**
     * Source service recorded in the ledger when the caller does not identify itself.
     */
    public static final String DEFAULT_SOURCE_SERVICE = "import-service";

    private final ProteinMergePolicy mergePolicy;
    private final ProteinEntryRepository proteinEntryRepository;
    private final KeywordRepository keywordRepository;
    private final GoTermRepository goTermRepository;
    private final CrossReferenceRepository crossReferenceRepository;
    private final ProteinCommentRepository proteinCommentRepository;
    private final ProteinPublicationRepository proteinPublicationRepository;
    private final ProteinFeatureRepository proteinFeatureRepository;
    private final HostOrganismRepository hostOrganismRepository;
    private final ProteinIngestionRepository proteinIngestionRepository;
    private final CatalogOutboxWriter outboxWriter;
    private final JdbcTemplate jdbcTemplate;

    /**
     * Merges one chunk of upserts into the catalog in a single transaction.
     *
     * @param ingestionId the ingestion (import job) identifier; the first chunk
     *                    registers the ledger row
     * @param sourceType  {@code FILE_DAT}, {@code FILE_TSV} or {@code UNIPROT_API}
     * @param entries     the chunk payload, in caller order (rejected items keep
     *                    their original index in the result)
     * @return chunk counters plus per-item rejections
     */
    @Transactional
    public IngestionChunkResult upsertChunk(String ingestionId, String sourceType,
                                            List<ProteinEntryUpsert> entries) {
        Objects.requireNonNull(ingestionId, "ingestionId must not be null");
        Objects.requireNonNull(sourceType, "sourceType must not be null");
        Objects.requireNonNull(entries, "entries must not be null");

        var ingestion = registerIngestion(ingestionId, sourceType);
        var correlationId = CorrelationContext.currentOrNew();
        var occurredAt = Instant.now();

        // Validate up front so rejected items never reach the lock/merge phase.
        var valid = new ArrayList<IndexedUpsert>(entries.size());
        var rejectedItems = new ArrayList<IngestionChunkResult.RejectedItem>();
        for (int i = 0; i < entries.size(); i++) {
            var incoming = entries.get(i);
            var reason = rejectionReason(incoming);
            if (reason == null) {
                valid.add(new IndexedUpsert(i, incoming));
            } else {
                rejectedItems.add(new IngestionChunkResult.RejectedItem(
                        i, incoming == null ? null : incoming.accession(), reason));
            }
        }

        var counters = new Counters();
        counters.rejected += rejectedItems.size();
        if (!valid.isEmpty()) {
            mergeChunk(ingestionId, valid, correlationId, occurredAt, counters);
        }

        ingestion.setCreatedCount(ingestion.getCreatedCount() + (int) counters.created);
        ingestion.setUpdatedCount(ingestion.getUpdatedCount() + (int) counters.updated);
        ingestion.setUnchangedCount(ingestion.getUnchangedCount() + (int) counters.unchanged);
        ingestion.setStaleCount(ingestion.getStaleCount() + (int) counters.stale);
        ingestion.setRejectedCount(ingestion.getRejectedCount() + (int) counters.rejected);

        log.debug("Chunk complete: ingestionId={} sourceType={} created={} updated={} "
                        + "unchanged={} stale={} rejected={}",
                ingestionId, sourceType, counters.created, counters.updated,
                counters.unchanged, counters.stale, counters.rejected);
        return new IngestionChunkResult(counters.created, counters.updated, counters.unchanged,
                counters.stale, counters.rejected, List.copyOf(rejectedItems));
    }

    // ── chunk pipeline ────────────────────────────────────────────────────────

    private void mergeChunk(String ingestionId, List<IndexedUpsert> valid,
                            String correlationId, Instant occurredAt, Counters counters) {
        // Process in accession order and take a transaction-scoped advisory lock
        // per accession first: SELECT ... FOR UPDATE only serializes chunks that
        // touch rows that already exist, so two concurrent chunks creating the
        // same accession would both see "absent" and both insert. The advisory
        // lock covers creates too, and taking them in the same sorted order
        // keeps concurrent chunks deadlock-free.
        var sorted = valid.stream()
                .sorted(Comparator.comparing((IndexedUpsert v) -> v.incoming().accession()))
                .toList();
        var accessions = sorted.stream().map(v -> v.incoming().accession()).toList();
        for (var accession : accessions) {
            // execute(), not queryForObject: pg_advisory_xact_lock returns void,
            // which the Postgres driver surfaces as a PGobject, not Void.
            jdbcTemplate.execute("SELECT pg_advisory_xact_lock(hashtext(?))",
                    (org.springframework.jdbc.core.PreparedStatementCallback<Void>) ps -> {
                        ps.setString(1, accession);
                        ps.execute();
                        return null;
                    });
        }
        var existingByAccession = proteinEntryRepository.findByAccessionInForUpdate(accessions).stream()
                .collect(Collectors.toMap(ProteinEntry::getAccession, Function.identity()));
        loadChildCollections(existingByAccession.values());

        var created = new ArrayList<ProteinEntry>();
        var updated = new ArrayList<ProteinEntry>();
        var newKeywords = new ArrayList<Keyword>();
        var newGoTerms = new ArrayList<GoTerm>();
        var newCrossReferences = new ArrayList<CrossReference>();
        var newComments = new ArrayList<ProteinComment>();
        var newPublications = new ArrayList<ProteinPublication>();

        for (var item : sorted) {
            var existing = existingByAccession.get(item.incoming().accession());
            var result = mergePolicy.merge(existing, item.incoming());
            switch (result.action()) {
                case CREATED -> {
                    result.mergedEntry().setRevision(1L);
                    result.mergedEntry().setLastIngestionId(ingestionId);
                    created.add(result.mergedEntry());
                    newKeywords.addAll(result.newKeywords());
                    newGoTerms.addAll(result.newGoTerms());
                    collectNewTransientChildren(result.mergedEntry(), newCrossReferences, newComments, newPublications);
                    counters.created++;
                }
                case UPDATED -> {
                    result.mergedEntry().setRevision(result.mergedEntry().getRevision() + 1);
                    result.mergedEntry().setLastIngestionId(ingestionId);
                    updated.add(result.mergedEntry());
                    newKeywords.addAll(result.newKeywords());
                    newGoTerms.addAll(result.newGoTerms());
                    collectNewTransientChildren(result.mergedEntry(), newCrossReferences, newComments, newPublications);
                    counters.updated++;
                }
                case UNCHANGED -> counters.unchanged++;
                case STALE -> counters.stale++;
            }
        }

        persistBatch(created, updated, newKeywords, newGoTerms,
                newCrossReferences, newComments, newPublications);
        outboxWriter.writeEntryChanged(created, CatalogOutboxWriter.EVENT_CREATED, correlationId, occurredAt);
        outboxWriter.writeEntryChanged(updated, CatalogOutboxWriter.EVENT_UPDATED, correlationId, occurredAt);
    }

    /**
     * Batch-loads every child collection for the locked entries in one query per
     * collection type, then attaches them to the managed entries so the merge
     * policy matches by natural key without N+1.
     *
     * <p>Collections are mutated in place ({@code clear} + {@code addAll}), never
     * replaced: replacing a persistent collection makes Hibernate treat the old
     * one as dereferenced and, with {@code orphanRemoval}, fail the commit with
     * "A collection with orphan deletion was no longer referenced".
     */
    private void loadChildCollections(Collection<ProteinEntry> entries) {
        if (entries.isEmpty()) {
            return;
        }
        var ids = entries.stream().map(ProteinEntry::getId).toList();

        var featuresByProtein = proteinFeatureRepository.findByProtein_IdIn(ids).stream()
                .collect(Collectors.groupingBy(f -> f.getProtein().getId()));
        var hostsByProtein = hostOrganismRepository.findByProtein_IdIn(ids).stream()
                .collect(Collectors.groupingBy(h -> h.getProtein().getId()));
        var xrefsByProtein = crossReferenceRepository.findByProtein_IdIn(ids).stream()
                .collect(Collectors.groupingBy(x -> x.getProtein().getId()));
        var commentsByProtein = proteinCommentRepository.findByProtein_IdIn(ids).stream()
                .collect(Collectors.groupingBy(c -> c.getProtein().getId()));
        var pubsByProtein = proteinPublicationRepository.findByProtein_IdIn(ids).stream()
                .collect(Collectors.groupingBy(p -> p.getProtein().getId()));

        for (var entry : entries) {
            replaceInPlace(entry.getFeatures(), featuresByProtein.getOrDefault(entry.getId(), List.of()));
            replaceInPlace(entry.getHostOrganisms(), hostsByProtein.getOrDefault(entry.getId(), List.of()));
            replaceInPlace(entry.getCrossReferences(), xrefsByProtein.getOrDefault(entry.getId(), List.of()));
            replaceInPlace(entry.getComments(), commentsByProtein.getOrDefault(entry.getId(), List.of()));
            replaceInPlace(entry.getPublications(), pubsByProtein.getOrDefault(entry.getId(), List.of()));
        }
    }

    private static <T> void replaceInPlace(Collection<T> target, Collection<T> loaded) {
        target.clear();
        target.addAll(loaded);
    }

    /**
     * Persists one chunk's material changes in batch: shared keywords/GO terms
     * first (resolving catalog-wide natural keys), then entries (cascading
     * features/host organisms), then the transient children.
     *
     * <p>Entries are flushed before the transient children are saved: the
     * transient children reference their entry, and the entry must have an id
     * (and be persisted) before the child insert runs.
     */
    private void persistBatch(List<ProteinEntry> created, List<ProteinEntry> updated,
                              List<Keyword> newKeywords, List<GoTerm> newGoTerms,
                              List<CrossReference> newCrossReferences,
                              List<ProteinComment> newComments,
                              List<ProteinPublication> newPublications) {
        linkSharedChildren(created, updated, newKeywords, newGoTerms);
        if (!created.isEmpty() || !updated.isEmpty()) {
            var all = new ArrayList<ProteinEntry>(created.size() + updated.size());
            all.addAll(created);
            all.addAll(updated);
            proteinEntryRepository.saveAll(all);
            proteinEntryRepository.flush();
        }
        if (!newCrossReferences.isEmpty()) {
            crossReferenceRepository.saveAll(newCrossReferences);
        }
        if (!newComments.isEmpty()) {
            proteinCommentRepository.saveAll(newComments);
        }
        if (!newPublications.isEmpty()) {
            proteinPublicationRepository.saveAll(newPublications);
        }
    }

    /**
     * Resolves new keywords/GO terms against the catalog-wide natural key and
     * links the stored rows onto their entries. New shared rows are inserted
     * once per chunk even when several entries reference them. Only the
     * transient members each entry actually carries are re-linked.
     *
     * <p>Transient candidates are detached from every entry before any
     * repository lookup: a lookup auto-flushes, and flushing a managed entry
     * that still references an unsaved transient shared child fails with
     * {@code TransientPropertyValueException}. Both collections are detached
     * up front, because the keyword lookup would otherwise auto-flush an entry
     * still carrying a transient GO term. New shared rows are flushed before
     * the entry flush so their inserts precede the join-table writes.
     */
    private void linkSharedChildren(List<ProteinEntry> created, List<ProteinEntry> updated,
                                    List<Keyword> newKeywords, List<GoTerm> newGoTerms) {
        var entries = new ArrayList<ProteinEntry>(created.size() + updated.size());
        entries.addAll(created);
        entries.addAll(updated);

        var wantedKeywordsByEntry = new LinkedHashMap<ProteinEntry, Set<String>>();
        var wantedGoTermsByEntry = new LinkedHashMap<ProteinEntry, Set<String>>();
        for (var entry : entries) {
            wantedKeywordsByEntry.put(entry, entry.getKeywords().stream()
                    .filter(k -> k.getId() == null)
                    .map(Keyword::getName)
                    .collect(Collectors.toSet()));
            entry.getKeywords().removeIf(k -> k.getId() == null);
            wantedGoTermsByEntry.put(entry, entry.getGoTerms().stream()
                    .filter(t -> t.getId() == null)
                    .map(GoTerm::getGoId)
                    .collect(Collectors.toSet()));
            entry.getGoTerms().removeIf(t -> t.getId() == null);
        }

        if (!newKeywords.isEmpty()) {
            var byName = new LinkedHashMap<String, Keyword>();
            for (var candidate : newKeywords) {
                byName.putIfAbsent(candidate.getName(), candidate);
            }
            var stored = keywordRepository.findAllByNameIn(byName.keySet()).stream()
                    .collect(Collectors.toMap(Keyword::getName, Function.identity()));
            var toInsert = byName.values().stream().filter(k -> !stored.containsKey(k.getName())).toList();
            if (!toInsert.isEmpty()) {
                keywordRepository.saveAll(toInsert);
                keywordRepository.flush();
            }
            for (var entry : entries) {
                for (var name : wantedKeywordsByEntry.get(entry)) {
                    entry.getKeywords().add(stored.getOrDefault(name, byName.get(name)));
                }
            }
        }

        if (!newGoTerms.isEmpty()) {
            var byGoId = new LinkedHashMap<String, GoTerm>();
            for (var candidate : newGoTerms) {
                byGoId.putIfAbsent(candidate.getGoId(), candidate);
            }
            var stored = goTermRepository.findAllByGoIdIn(byGoId.keySet()).stream()
                    .collect(Collectors.toMap(GoTerm::getGoId, Function.identity()));
            var toInsert = new ArrayList<GoTerm>();
            for (var candidate : byGoId.values()) {
                var existing = stored.get(candidate.getGoId());
                if (existing == null) {
                    toInsert.add(candidate);
                } else {
                    ProteinMergePolicy.mergeGoTermFields(existing, candidate.getAspect(), candidate.getDescription());
                }
            }
            if (!toInsert.isEmpty()) {
                goTermRepository.saveAll(toInsert);
                goTermRepository.flush();
            }
            for (var entry : entries) {
                for (var goId : wantedGoTermsByEntry.get(entry)) {
                    entry.getGoTerms().add(stored.getOrDefault(goId, byGoId.get(goId)));
                }
            }
        }
    }

    private void collectNewTransientChildren(ProteinEntry entry,
                                             List<CrossReference> newCrossReferences,
                                             List<ProteinComment> newComments,
                                             List<ProteinPublication> newPublications) {
        entry.getCrossReferences().stream().filter(x -> x.getId() == null).forEach(newCrossReferences::add);
        entry.getComments().stream().filter(c -> c.getId() == null).forEach(newComments::add);
        entry.getPublications().stream().filter(p -> p.getId() == null).forEach(newPublications::add);
    }

    // ── ledger ────────────────────────────────────────────────────────────────

    private ProteinIngestion registerIngestion(String ingestionId, String sourceType) {
        return proteinIngestionRepository.findById(ingestionId)
                .orElseGet(() -> proteinIngestionRepository.save(ProteinIngestion.builder()
                        .id(ingestionId)
                        .sourceService(DEFAULT_SOURCE_SERVICE)
                        .sourceType(sourceType)
                        .build()));
    }

    // ── validation ────────────────────────────────────────────────────────────

    /**
     * Per-item rejection check. Bean Validation on the controller (task 4.6)
     * rejects malformed payloads wholesale; this service-level guard keeps a
     * single bad item from aborting a chunk when called programmatically.
     * Returns {@code null} when the item is mergeable.
     */
    private String rejectionReason(ProteinEntryUpsert incoming) {
        if (incoming == null) {
            return "Entry is null";
        }
        if (incoming.accession() == null || incoming.accession().isBlank()) {
            return "Accession is required";
        }
        if (incoming.entryName() == null || incoming.entryName().isBlank()) {
            return "Entry name is required";
        }
        if (incoming.organismName() == null || incoming.organismName().isBlank()) {
            return "Organism name is required";
        }
        if (incoming.taxid() == null) {
            return "Taxid is required";
        }
        if (incoming.length() == null) {
            return "Length is required";
        }
        if (incoming.evidenceLevel() == null) {
            return "Evidence level is required";
        }
        return null;
    }

    private record IndexedUpsert(int index, ProteinEntryUpsert incoming) {
    }

    private static final class Counters {
        private long created;
        private long updated;
        private long unchanged;
        private long stale;
        private long rejected;
    }
}

