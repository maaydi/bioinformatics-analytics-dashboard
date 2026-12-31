package com.bioinformatics.geneservice.catalog.service;

import com.bioinformatics.common.correlation.CorrelationContext;
import com.bioinformatics.common.exception.ConflictException;
import com.bioinformatics.gene.model.v1.IngestionChunkResult;
import com.bioinformatics.gene.model.v1.IngestionChunkResult.RejectedItem;
import com.bioinformatics.gene.model.v1.ProteinEntryUpsert;
import com.bioinformatics.gene.model.v1.event.CatalogActor;
import com.bioinformatics.geneservice.catalog.entity.CrossReference;
import com.bioinformatics.geneservice.catalog.entity.ProteinComment;
import com.bioinformatics.geneservice.catalog.entity.ProteinEntry;
import com.bioinformatics.geneservice.catalog.entity.ProteinPublication;
import com.bioinformatics.geneservice.catalog.repository.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.PreparedStatementCallback;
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
 *   <li>Reject the items that the catalog cannot store ({@link ProteinUpsertValidator}), so that
 *       they do not abort the chunk.</li>
 *   <li>Lock existing entries {@code SELECT … FOR UPDATE} ordered by accession
 *       (deadlock-free for concurrent chunks on overlapping accessions) and
 *       batch-load their child collections (no N+1).</li>
 *   <li>Merge each item with the pure {@link ProteinMergePolicy}.</li>
 *   <li>Batch-write the material changes (shared keywords/GO terms, entries,
 *       transient children) and write one outbox row per changed entry via a
 *       JDBC batch ({@link CatalogOutboxWriter}).</li>
 *   <li>Add the chunk counters to the ledger row and return them. If the ingestion is already
 *       completed, the whole chunk is rolled back.</li>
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
     * {@link CatalogActor#type()} of a person.
     */
    public static final String ACTOR_TYPE_USER = "USER";
    /**
     * {@link CatalogActor#type()} of a service that acts on its own.
     */
    public static final String ACTOR_TYPE_SERVICE = "SERVICE";

    private final ProteinUpsertValidator validator;
    private final ProteinMergePolicy mergePolicy;
    private final SharedTermResolver sharedTerms;
    private final GoEvidenceStore goEvidence;
    private final ProteinEntryRepository proteinEntryRepository;
    private final CrossReferenceRepository crossReferenceRepository;
    private final ProteinCommentRepository proteinCommentRepository;
    private final ProteinPublicationRepository proteinPublicationRepository;
    private final ProteinIngestionRepository proteinIngestionRepository;
    private final CatalogOutboxWriter outboxWriter;
    private final JdbcTemplate jdbcTemplate;
    private final CatalogMetrics metrics;

    /**
     * Merges one chunk of upserts into the catalog in a single transaction.
     *
     * <p>Every item is counted once. When a chunk contains an accession more than once, its items are merged in
     * caller order, but the entry gets one new revision and one outbox row, because only the final state is committed.
     *
     * @param ingestionId the ingestion (import job) identifier; the first chunk
     *                    registers the ledger row
     * @param sourceType  {@code FILE_DAT}, {@code FILE_TSV} or {@code UNIPROT_API}
     * @param actor       who started the ingestion and which service sends it; stored in the
     *                    ledger by the first chunk and in every event
     * @param entries     the chunk payload, in caller order (rejected items keep
     *                    their original index in the result)
     * @return chunk counters plus per-item rejections
     * @throws ConflictException if the ingestion is already completed
     */
    @Transactional
    public IngestionChunkResult upsertChunk(String ingestionId, String sourceType, CatalogActor actor,
                                            List<ProteinEntryUpsert> entries) {
        Objects.requireNonNull(ingestionId, "ingestionId must not be null");
        Objects.requireNonNull(sourceType, "sourceType must not be null");
        Objects.requireNonNull(actor, "actor must not be null");
        Objects.requireNonNull(actor.sourceService(), "actor.sourceService must not be null");
        Objects.requireNonNull(entries, "entries must not be null");

        proteinIngestionRepository.register(ingestionId, actor.sourceService(), sourceType,
                ACTOR_TYPE_USER.equals(actor.type()) ? actor.identity() : null);

        var outcome = new ChunkOutcome();
        var valid = rejectUnstorable(entries, outcome);
        if (!valid.isEmpty()) {
            mergeChunk(valid, outcome);
            persist(ingestionId, outcome);
            var correlationId = CorrelationContext.currentOrNew();
            var occurredAt = Instant.now();
            outboxWriter.writeEntryChanged(List.copyOf(outcome.created.values()),
                    CatalogOutboxWriter.EVENT_CREATED, correlationId, actor, occurredAt);
            outboxWriter.writeEntryChanged(List.copyOf(outcome.updated.values()),
                    CatalogOutboxWriter.EVENT_UPDATED, correlationId, actor, occurredAt);
        }

        // Checked here and not at the start: this update waits for a completion that runs at the same time.
        var counted = proteinIngestionRepository.addCounts(ingestionId, outcome.createdCount, outcome.updatedCount,
                outcome.unchangedCount, outcome.staleCount, outcome.rejected.size());
        if (counted == 0) {
            throw new ConflictException("Ingestion is already completed: " + ingestionId);
        }

        countAfterCommit(sourceType, outcome);
        log.debug("Chunk complete: ingestionId={} sourceType={} created={} updated={} "
                        + "unchanged={} stale={} rejected={}",
                ingestionId, sourceType, outcome.createdCount, outcome.updatedCount,
                outcome.unchangedCount, outcome.staleCount, outcome.rejected.size());
        return outcome.toResult();
    }

    /** A chunk that is rolled back is not counted; its retry is. */
    private void countAfterCommit(String sourceType, ChunkOutcome outcome) {
        CatalogMetrics.afterCommit(() -> metrics.recordMerge(sourceType, outcome.createdCount, outcome.updatedCount,
                outcome.unchangedCount, outcome.staleCount, outcome.rejected.size()));
    }

    // ── validation ────────────────────────────────────────────────────────────

    private List<IndexedUpsert> rejectUnstorable(List<ProteinEntryUpsert> entries, ChunkOutcome outcome) {
        var candidates = new ArrayList<IndexedUpsert>(entries.size());
        for (int i = 0; i < entries.size(); i++) {
            var item = new IndexedUpsert(i, entries.get(i));
            var reason = validator.rejectionReason(item.incoming());
            if (reason == null) {
                candidates.add(item);
            } else {
                outcome.reject(item, reason);
            }
        }

        var incompleteGoIds = candidates.stream()
                .flatMap(item -> validator.incompleteGoIds(item.incoming()).stream())
                .collect(Collectors.toSet());
        if (incompleteGoIds.isEmpty()) {
            return candidates;
        }
        var storedGoIds = sharedTerms.storedGoIds(incompleteGoIds);
        var valid = new ArrayList<IndexedUpsert>(candidates.size());
        for (var item : candidates) {
            if (storedGoIds.containsAll(validator.incompleteGoIds(item.incoming()))) {
                valid.add(item);
            } else {
                outcome.reject(item, "A new GO term needs an aspect and a description");
            }
        }
        return valid;
    }

    // ── chunk pipeline ────────────────────────────────────────────────────────

    private void mergeChunk(List<IndexedUpsert> valid, ChunkOutcome outcome) {
        var sorted = valid.stream()
                .sorted(Comparator.comparing((IndexedUpsert item) -> item.incoming().accession()))
                .toList();
        var accessions = sorted.stream().map(item -> item.incoming().accession()).distinct().toList();
        lockAccessions(accessions);
        var entries = proteinEntryRepository.findByAccessionInForUpdate(accessions).stream()
                .collect(Collectors.toMap(ProteinEntry::getAccession, Function.identity()));
        loadChildCollections(entries.values());

        for (var item : sorted) {
            var accession = item.incoming().accession();
            var existing = entries.get(accession);
            if (existing == null) {
                var missing = validator.missingForNewEntry(item.incoming());
                if (missing != null) {
                    outcome.reject(item, missing);
                    continue;
                }
            }
            var result = mergePolicy.merge(existing, item.incoming());
            entries.put(accession, result.mergedEntry());
            outcome.add(accession, result);
        }
    }

    /**
     * Takes a transaction-scoped advisory lock per accession first: {@code SELECT … FOR UPDATE} only serializes
     * chunks that touch rows that already exist, so two concurrent chunks creating the same accession would both
     * see "absent" and both insert. The advisory lock covers creates too, and taking them in the same sorted order
     * keeps concurrent chunks deadlock-free.
     */
    private void lockAccessions(List<String> accessions) {
        for (var accession : accessions) {
            jdbcTemplate.execute("SELECT pg_advisory_xact_lock(hashtext(?))",
                    (PreparedStatementCallback<Void>) ps -> {
                        ps.setString(1, accession);
                        ps.execute();
                        return null;
                    });
        }
    }

    /**
     * Loads every child collection of the locked entries in one query per collection, so that the merge policy
     * matches by natural key without N+1. The mapped collections are fetched by Hibernate; the transient ones
     * have their own repositories.
     */
    private void loadChildCollections(Collection<ProteinEntry> entries) {
        if (entries.isEmpty()) {
            return;
        }
        proteinEntryRepository.fetchFeatures(entries);
        proteinEntryRepository.fetchHostOrganisms(entries);
        proteinEntryRepository.fetchKeywords(entries);
        proteinEntryRepository.fetchGoTerms(entries);
        goEvidence.load(entries);

        var ids = entries.stream().map(ProteinEntry::getId).toList();
        var xrefsByProtein = crossReferenceRepository.findByProtein_IdIn(ids).stream()
                .collect(Collectors.groupingBy(x -> x.getProtein().getId()));
        var commentsByProtein = proteinCommentRepository.findByProtein_IdIn(ids).stream()
                .collect(Collectors.groupingBy(c -> c.getProtein().getId()));
        var pubsByProtein = proteinPublicationRepository.findByProtein_IdIn(ids).stream()
                .collect(Collectors.groupingBy(p -> p.getProtein().getId()));
        for (var entry : entries) {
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
     * features/host organisms), then the GO evidence codes and the transient children.
     *
     * <p>Entries are flushed before the transient children are saved: the
     * transient children reference their entry, and the entry must have an id
     * (and be persisted) before the child insert runs.
     */
    private void persist(String ingestionId, ChunkOutcome outcome) {
        outcome.created.values().forEach(entry -> entry.setRevision(1L));
        outcome.updated.values().forEach(entry -> entry.setRevision(entry.getRevision() + 1));
        var changed = new ArrayList<ProteinEntry>(outcome.created.size() + outcome.updated.size());
        changed.addAll(outcome.created.values());
        changed.addAll(outcome.updated.values());
        if (changed.isEmpty()) {
            return;
        }
        changed.forEach(entry -> entry.setLastIngestionId(ingestionId));

        sharedTerms.link(changed);
        proteinEntryRepository.saveAll(changed);
        proteinEntryRepository.flush();
        goEvidence.save(changed);
        saveNewTransientChildren(changed);
    }

    private void saveNewTransientChildren(List<ProteinEntry> changed) {
        var newCrossReferences = new ArrayList<CrossReference>();
        var newComments = new ArrayList<ProteinComment>();
        var newPublications = new ArrayList<ProteinPublication>();
        for (var entry : changed) {
            entry.getCrossReferences().stream().filter(x -> x.getId() == null).forEach(newCrossReferences::add);
            entry.getComments().stream().filter(c -> c.getId() == null).forEach(newComments::add);
            entry.getPublications().stream().filter(p -> p.getId() == null).forEach(newPublications::add);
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

    private record IndexedUpsert(int index, ProteinEntryUpsert incoming) {
    }

    /**
     * What happened to the items of a chunk, and the entries to write, by accession.
     */
    private static final class ChunkOutcome {
        private final Map<String, ProteinEntry> created = new LinkedHashMap<>();
        private final Map<String, ProteinEntry> updated = new LinkedHashMap<>();
        private final List<RejectedItem> rejected = new ArrayList<>();
        private int createdCount;
        private int updatedCount;
        private int unchangedCount;
        private int staleCount;

        private void add(String accession, MergeResult result) {
            switch (result.action()) {
                case CREATED -> {
                    created.put(accession, result.mergedEntry());
                    createdCount++;
                }
                case UPDATED -> {
                    // An entry created by an earlier item of this chunk is still one new entry
                    if (!created.containsKey(accession)) {
                        updated.put(accession, result.mergedEntry());
                    }
                    updatedCount++;
                }
                case UNCHANGED -> unchangedCount++;
                case STALE -> staleCount++;
            }
        }

        private void reject(IndexedUpsert item, String reason) {
            rejected.add(new RejectedItem(item.index(),
                    item.incoming() == null ? null : item.incoming().accession(), reason));
        }

        private IngestionChunkResult toResult() {
            return new IngestionChunkResult(createdCount, updatedCount, unchangedCount, staleCount, rejected.size(),
                    rejected.stream().sorted(Comparator.comparingInt(RejectedItem::itemIndex)).toList());
        }
    }
}
