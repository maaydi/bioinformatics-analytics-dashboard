package com.bioinformatics.geneservice.catalog.service;

import com.bioinformatics.common.exception.ConflictException;
import com.bioinformatics.gene.model.v1.*;
import com.bioinformatics.gene.model.v1.event.CatalogActor;
import com.bioinformatics.geneservice.catalog.repository.ProteinEntryRepository;
import com.bioinformatics.geneservice.catalog.repository.ProteinIngestionRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cache.CacheManager;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Integration tests for {@link ProteinIngestionService} against a real
 * PostgreSQL (Testcontainers): chunk transaction, outbox rows, ledger
 * counters, idempotent re-apply, rejected and repeated items, and concurrent
 * chunks.
 */
@Testcontainers
@SpringBootTest(properties = {
        "app.legacy-catalog.enabled=true",
        "spring.jpa.properties.hibernate.generate_statistics=true"})
class ProteinIngestionServiceIntegrationTest {

    @MockitoBean
    private CacheManager cacheManager;

    @Autowired
    private ProteinIngestionService ingestionService;

    @Autowired
    private ProteinIngestionCompletionService completionService;

    @Autowired
    private ProteinEntryRepository entries;

    @Autowired
    private ProteinIngestionRepository ingestions;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TransactionTemplate transactions;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @Autowired
    private MeterRegistry meters;

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final CatalogActor ADMIN = new CatalogActor("42", "USER", "import-service");

    private ProteinEntryUpsert.ProteinEntryUpsertBuilder protein(String accession) {
        return ProteinEntryUpsert.builder()
                .accession(accession)
                .entryName(accession)
                .organismName("Homo sapiens")
                .taxid(9606)
                .length(100)
                .evidenceLevel((short) 1);
    }

    private static List<String> texts(JsonNode array) {
        var values = new ArrayList<String>();
        array.forEach(node -> values.add(node.asText()));
        return values;
    }

    private ProteinEntryUpsert detailed(String accession) {
        return protein(accession)
                .entryName("DETAILED_" + accession)
                .proteinFullName("Detailed protein " + accession)
                .keywords(List.of("Shared keyword"))
                .goTerms(Set.of(new GoTermUpsert("GO:9500001", 'P', "Original description", null)))
                .features(Set.of(new ProteinFeatureUpsert("CHAIN", 1, 100, "Chain", null, null)))
                .hostOrganisms(Set.of(new HostOrganismUpsert(9606, "Homo sapiens")))
                .crossReferences(Set.of(new CrossReferenceUpsert("PDB", "1ABC", null, null)))
                .comments(Set.of(new ProteinCommentUpsert("FUNCTION", "Does something")))
                .publications(Set.of(new ProteinPublicationUpsert(null, "12345", null, null, "A Study", null)))
                .build();
    }

    @Test
    void chunkCreatesEntriesWritesOutboxRowsAndLedgerCounters() throws Exception {
        var result = ingestionService.upsertChunk("ing-it-1", "FILE_DAT", ADMIN,
                List.of(detailed("P20001"), protein("P20002").build()));

        assertThat(result.created()).isEqualTo(2);
        assertThat(result.updated()).isZero();

        var ledger = ingestions.findById("ing-it-1").orElseThrow();
        assertThat(ledger.getStatus()).isEqualTo("IN_PROGRESS");
        assertThat(ledger.getCreatedCount()).isEqualTo(2);
        assertThat(ledger.getSourceType()).isEqualTo("FILE_DAT");
        assertThat(ledger.getSourceService()).isEqualTo("import-service");
        assertThat(ledger.getInitiatedBy()).isEqualTo("42");
        assertThat(ledger.getStartedAt()).isNotNull();

        var stored = entries.findBaseDetails("P20001").orElseThrow();
        assertThat(stored.getRevision()).isEqualTo(1L);
        assertThat(stored.getLastIngestionId()).isEqualTo("ing-it-1");
        assertThat(stored.getFeatures()).hasSize(1);
        assertThat(entries.findAdditionalDetails("P20001").orElseThrow().getHostOrganisms()).hasSize(1);

        // Scope to this chunk's accessions: tests share one container database,
        // so an unscoped query also sees rows written by earlier tests.
        var rows = jdbcTemplate.queryForList(
                "SELECT aggregate_type, aggregate_id, aggregate_version, event_type, topic, message_key, payload, correlation_id, published_at FROM catalog_outbox WHERE aggregate_id IN ('P20001', 'P20002') ORDER BY aggregate_id");
        assertThat(rows).hasSize(2);
        var first = rows.getFirst();
        assertThat(first.get("aggregate_type")).isEqualTo("PROTEIN_ENTRY");
        assertThat(first.get("aggregate_id")).isEqualTo("P20001");
        assertThat(first.get("aggregate_version")).isEqualTo(1L);
        assertThat(first.get("event_type")).isEqualTo("CREATED");
        assertThat(first.get("topic")).isEqualTo("catalog.protein-entry.changed.v1");
        assertThat(first.get("message_key")).isEqualTo("P20001");
        assertThat(first.get("published_at")).isNull();
        assertThat(first.get("correlation_id")).isNotNull();

        // jsonb columns surface as PGobject; toString() yields the JSON text.
        var payload = JSON.readTree(String.valueOf(first.get("payload")));
        assertThat(payload.get("eventType").asText()).isEqualTo("CREATED");
        assertThat(payload.get("schemaVersion").asInt()).isEqualTo(1);
        assertThat(payload.get("aggregateVersion").asLong()).isEqualTo(1L);
        assertThat(payload.get("actor").get("identity").asText()).isEqualTo("42");
        assertThat(payload.get("actor").get("type").asText()).isEqualTo("USER");
        assertThat(payload.get("actor").get("sourceService").asText()).isEqualTo("import-service");
        assertThat(payload.get("payload").get("accession").asText()).isEqualTo("P20001");
        assertThat(payload.get("payload").get("revision").asLong()).isEqualTo(1L);
        assertThat(texts(payload.get("payload").get("keywords"))).contains("Shared keyword");
        assertThat(texts(payload.get("payload").get("goTermIds"))).contains("GO:9500001");
        assertThat(texts(payload.get("payload").get("featureTypes"))).contains("CHAIN");
        assertThat(texts(payload.get("payload").get("crossReferenceSources"))).contains("PDB");
        assertThat(payload.get("payload").has("sequence")).isFalse();
    }

    @Test
    void reapplyingSameChunkIsNoOpAndWritesNoNewOutboxRows() {
        var chunk = List.of(detailed("P20011"));
        assertThat(ingestionService.upsertChunk("ing-it-2", "FILE_DAT", ADMIN, chunk).created()).isEqualTo(1);

        var replay = ingestionService.upsertChunk("ing-it-2", "FILE_DAT", ADMIN, chunk);
        assertThat(replay.unchanged()).isEqualTo(1);
        assertThat(replay.created()).isZero();
        assertThat(replay.updated()).isZero();

        assertThat(entries.findByAccession("P20011").orElseThrow().getRevision()).isEqualTo(1L);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM catalog_outbox WHERE aggregate_id = 'P20011'", Integer.class))
                .isEqualTo(1);
        var ledger = ingestions.findById("ing-it-2").orElseThrow();
        assertThat(ledger.getCreatedCount()).isEqualTo(1);
        assertThat(ledger.getUnchangedCount()).isEqualTo(1);
    }

    @Test
    void lightThenDetailedEnrichesAndWritesUpdatedEvent() {
        ingestionService.upsertChunk("ing-it-3", "FILE_DAT", ADMIN,
                List.of(protein("P20021").build()));

        var result = ingestionService.upsertChunk("ing-it-3", "UNIPROT_API", ADMIN,
                List.of(detailed("P20021")));

        assertThat(result.updated()).isEqualTo(1);
        var stored = entries.findBaseDetails("P20021").orElseThrow();
        assertThat(stored.getRevision()).isEqualTo(2L);
        assertThat(stored.getProteinFullName()).isEqualTo("Detailed protein P20021");
        assertThat(stored.getKeywords()).hasSize(1);
        assertThat(stored.getGoTerms()).hasSize(1);
        assertThat(stored.getFeatures()).hasSize(1);

        var rows = jdbcTemplate.queryForList(
                "SELECT event_type, aggregate_version FROM catalog_outbox WHERE aggregate_id = 'P20021' ORDER BY id");
        assertThat(rows).hasSize(2);
        assertThat(rows.get(0).get("event_type")).isEqualTo("CREATED");
        assertThat(rows.get(1).get("event_type")).isEqualTo("UPDATED");
        assertThat(rows.get(1).get("aggregate_version")).isEqualTo(2L);
    }

    @Test
    void staleEntryVersionIsCountedAndLeavesEntryUntouched() {
        ingestionService.upsertChunk("ing-it-4", "FILE_DAT", ADMIN,
                List.of(protein("P20031").entryVersion((short) 10).build()));

        var result = ingestionService.upsertChunk("ing-it-4", "FILE_DAT", ADMIN,
                List.of(protein("P20031").entryVersion((short) 5).entryName("STALE").build()));

        assertThat(result.stale()).isEqualTo(1);
        var stored = entries.findByAccession("P20031").orElseThrow();
        assertThat(stored.getEntryName()).isEqualTo("P20031");
        assertThat(stored.getRevision()).isEqualTo(1L);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM catalog_outbox WHERE aggregate_id = 'P20031'", Integer.class))
                .isEqualTo(1);
    }

    @Test
    void concurrentChunksOnOverlappingAccessionsDoNotDeadlock() throws Exception {
        var accessions = List.of("P20041", "P20042", "P20043", "P20044");
        try (var executor = Executors.newFixedThreadPool(2)) {
            var forward = CompletableFuture.runAsync(() -> ingestionService.upsertChunk(
                    "ing-it-5a", "FILE_DAT", ADMIN,
                    accessions.stream().map(a -> protein(a).entryName("A_" + a).build()).toList()), executor);
            var reverse = CompletableFuture.runAsync(() -> ingestionService.upsertChunk(
                    "ing-it-5b", "FILE_DAT", ADMIN,
                    accessions.reversed().stream().map(a -> protein(a).entryName("B_" + a).build()).toList()), executor);
            CompletableFuture.allOf(forward, reverse).join();
        }

        for (var accession : accessions) {
            var stored = entries.findByAccession(accession).orElseThrow();
            assertThat(stored.getRevision()).isEqualTo(2L);
            assertThat(stored.getEntryName()).matches("[AB]_" + accession);
        }
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM catalog_outbox WHERE aggregate_id IN ('P20041','P20042','P20043','P20044')",
                Integer.class)).isEqualTo(8);
    }

    @Test
    void invalidItemsAreRejectedAndDoNotAbortChunk() {
        var result = ingestionService.upsertChunk("ing-it-6", "FILE_DAT", ADMIN, List.of(
                protein("P20051").build(),
                ProteinEntryUpsert.builder().accession("P20052").build(),
                protein("P20053").build()));

        assertThat(result.created()).isEqualTo(2);
        assertThat(result.rejected()).isEqualTo(1);
        assertThat(result.rejectedItems()).hasSize(1);
        assertThat(result.rejectedItems().getFirst().itemIndex()).isEqualTo(1);
        assertThat(entries.findByAccession("P20051")).isPresent();
        assertThat(entries.findByAccession("P20053")).isPresent();
        assertThat(entries.findByAccession("P20052")).isEmpty();
        assertThat(ingestions.findById("ing-it-6").orElseThrow().getRejectedCount()).isEqualTo(1);
    }

    @Test
    void sharedKeywordAndGoTermAreStoredOnceAcrossAccessions() {
        ingestionService.upsertChunk("ing-it-7", "FILE_DAT", ADMIN, List.of(
                protein("P20061").keywords(List.of("Shared")).goTerms(Set.of(new GoTermUpsert("GO:9500002", 'P', "Desc", null))).build(),
                protein("P20062").keywords(List.of("Shared")).goTerms(Set.of(new GoTermUpsert("GO:9500002", 'P', "Desc", null))).build()));

        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM keyword WHERE name = 'Shared'", Integer.class))
                .isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM go_term WHERE go_id = 'GO:9500002'", Integer.class))
                .isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM protein_keyword WHERE keyword_id = (SELECT id FROM keyword WHERE name = 'Shared')", Integer.class))
                .isEqualTo(2);
    }

    @Test
    void sharedTermsAreLinkedOnlyToTheEntriesThatHaveThem() {
        ingestionService.upsertChunk("ing-it-8", "FILE_DAT", ADMIN, List.of(
                protein("P20071").keywords(List.of("Stored kw"))
                        .goTerms(Set.of(new GoTermUpsert("GO:9500003", 'P', "Old", null))).build()));

        ingestionService.upsertChunk("ing-it-8", "FILE_DAT", ADMIN, List.of(
                protein("P20072").keywords(List.of("Stored kw", "New kw"))
                        .goTerms(Set.of(new GoTermUpsert("GO:9500003", null, "New", null))).build(),
                protein("P20073").build()));

        assertThat(keywordsOf("P20072")).containsExactly("New kw", "Stored kw");
        assertThat(keywordsOf("P20073")).isEmpty();
        assertThat(jdbcTemplate.queryForMap("SELECT aspect, description FROM go_term WHERE go_id = 'GO:9500003'"))
                .containsEntry("aspect", "P").containsEntry("description", "New");
    }

    @Test
    void goEvidenceCodesBelongToTheProteinAndAreMergedLikeOtherValues() {
        ingestEvidence("P20151", "IEA");
        ingestEvidence("P20152", "IDA");
        assertThat(evidenceOf("P20151")).containsExactly("GO:9500006 IEA");
        assertThat(evidenceOf("P20152")).containsExactly("GO:9500006 IDA");

        assertThat(ingestEvidence("P20151", "IEA").unchanged()).as("same code").isEqualTo(1);
        assertThat(ingestEvidence("P20151", null).unchanged()).as("absent code keeps the stored one").isEqualTo(1);
        assertThat(evidenceOf("P20151")).containsExactly("GO:9500006 IEA");
        assertThat(eventsOf("P20151")).hasSize(1);

        assertThat(ingestEvidence("P20151", "IMP").updated()).as("new code").isEqualTo(1);
        assertThat(evidenceOf("P20151")).containsExactly("GO:9500006 IMP");
        assertThat(evidenceOf("P20152")).containsExactly("GO:9500006 IDA");
        assertThat(eventsOf("P20151")).hasSize(2);
    }

    private IngestionChunkResult ingestEvidence(String accession, String code) {
        return ingestionService.upsertChunk("ing-it-18", "FILE_DAT", ADMIN, List.of(protein(accession)
                .goTerms(Set.of(new GoTermUpsert("GO:9500006", 'P', "Evidence", code))).build()));
    }

    private List<String> evidenceOf(String accession) {
        return jdbcTemplate.queryForList("""
                SELECT g.go_id || ' ' || l.evidence_code FROM protein_go_term l JOIN go_term g ON g.id = l.go_term_id
                JOIN protein_entry p ON p.id = l.protein_id WHERE p.accession = ? ORDER BY 1""",
                String.class, accession);
    }

    @Test
    void repeatedNewAccessionCreatesOneEntryAndOneEvent() {
        var result = ingestionService.upsertChunk("ing-it-9", "FILE_DAT", ADMIN, List.of(
                protein("P20081").keywords(List.of("Repeat kw 1"))
                        .crossReferences(Set.of(new CrossReferenceUpsert("PDB", "1ABC", null, null))).build(),
                protein("P20082").build(),
                protein("P20081").entryName("LAST").keywords(List.of("Repeat kw 1", "Repeat kw 2"))
                        .crossReferences(Set.of(new CrossReferenceUpsert("PDB", "1ABC", "X-ray", null))).build()));

        assertThat(result.created()).isEqualTo(2);
        assertThat(result.updated()).isEqualTo(1);
        var stored = entries.findByAccession("P20081").orElseThrow();
        assertThat(stored.getEntryName()).isEqualTo("LAST");
        assertThat(stored.getRevision()).isEqualTo(1L);
        assertThat(keywordsOf("P20081")).containsExactly("Repeat kw 1", "Repeat kw 2");
        assertThat(jdbcTemplate.queryForList("SELECT secondary_id FROM cross_reference WHERE protein_id = ?",
                String.class, stored.getId())).containsExactly("X-ray");
        assertThat(eventsOf("P20081")).containsExactly("CREATED 1 LAST");
    }

    @Test
    void repeatedStoredAccessionGetsOneRevisionAndOneEvent() {
        ingestionService.upsertChunk("ing-it-10", "FILE_DAT", ADMIN, List.of(protein("P20091").build()));

        var result = ingestionService.upsertChunk("ing-it-10", "FILE_DAT", ADMIN, List.of(
                protein("P20091").entryName("ONE").build(),
                protein("P20091").entryName("TWO").build()));

        assertThat(result.updated()).isEqualTo(2);
        assertThat(entries.findByAccession("P20091").orElseThrow().getRevision()).isEqualTo(2L);
        assertThat(eventsOf("P20091")).containsExactly("CREATED 1 P20091", "UPDATED 2 TWO");
    }

    @Test
    void itemsThatTheDatabaseWouldRefuseDoNotAbortTheChunk() {
        var result = ingestionService.upsertChunk("ing-it-11", "FILE_DAT", ADMIN, List.of(
                protein("P20101").build(),
                protein("P20102").evidenceLevel((short) 9).build(),
                protein("P20103").goTerms(Set.of(new GoTermUpsert("GO:9500004", null, "No aspect", null))).build(),
                protein("P20104").proteinFullName("a" + (char) 0 + "b").build(),
                protein("P20105").hostOrganisms(Set.of(new HostOrganismUpsert(1, null))).build(),
                protein("P20106").metadataJsonb("{not json").build(),
                protein("P20107").build()));

        assertThat(result.created()).isEqualTo(2);
        assertThat(result.rejectedItems()).extracting(IngestionChunkResult.RejectedItem::itemIndex)
                .containsExactly(1, 2, 3, 4, 5);
        assertThat(jdbcTemplate.queryForList(
                "SELECT accession FROM protein_entry WHERE accession LIKE 'P2010%' ORDER BY accession", String.class))
                .containsExactly("P20101", "P20107");
        assertThat(ingestions.findById("ing-it-11").orElseThrow().getRejectedCount()).isEqualTo(5);
    }

    @Test
    void concurrentChunksWithTheSameNewTermsBothSucceed() throws Exception {
        var goTerm = Set.of(new GoTermUpsert("GO:9500005", 'P', "Concurrent", null));
        overlap(() -> ingestionService.upsertChunk("ing-it-12a", "FILE_DAT", ADMIN,
                        List.of(protein("P20111").keywords(List.of("Concurrent kw")).goTerms(goTerm).build())),
                () -> ingestionService.upsertChunk("ing-it-12b", "FILE_DAT", ADMIN,
                        List.of(protein("P20112").keywords(List.of("Concurrent kw")).goTerms(goTerm).build())));

        assertThat(keywordsOf("P20111")).containsExactly("Concurrent kw");
        assertThat(keywordsOf("P20112")).containsExactly("Concurrent kw");
        assertThat(jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM protein_go_term l JOIN go_term g ON g.id = l.go_term_id
                WHERE g.go_id = 'GO:9500005'""", Integer.class)).isEqualTo(2);
    }

    @Test
    void concurrentFirstChunksOfOneIngestionAreBothCounted() throws Exception {
        overlap(() -> ingestionService.upsertChunk("ing-it-13", "FILE_DAT", ADMIN, List.of(protein("P20121").build())),
                () -> ingestionService.upsertChunk("ing-it-13", "FILE_DAT", ADMIN, List.of(protein("P20122").build())));

        assertThat(ingestions.findById("ing-it-13").orElseThrow().getCreatedCount()).isEqualTo(2);
    }

    @Test
    void concurrentLaterChunksOfOneIngestionAreBothCounted() throws Exception {
        ingestionService.upsertChunk("ing-it-14", "FILE_DAT", ADMIN, List.of());
        overlap(() -> ingestionService.upsertChunk("ing-it-14", "FILE_DAT", ADMIN, List.of(protein("P20131").build())),
                () -> ingestionService.upsertChunk("ing-it-14", "FILE_DAT", ADMIN, List.of(protein("P20132").build())));

        assertThat(ingestions.findById("ing-it-14").orElseThrow().getCreatedCount()).isEqualTo(2);
    }

    @Test
    void serviceActorLeavesTheInitiatingUserEmpty() {
        ingestionService.upsertChunk("ing-it-15", "FILE_DAT",
                new CatalogActor("import-service", "SERVICE", "import-service"), List.of());

        assertThat(ingestions.findById("ing-it-15").orElseThrow().getInitiatedBy()).isNull();
    }

    @Test
    void rollbackLeavesNoEntryEventOrLedgerRow() {
        assertThatThrownBy(() -> transactions.executeWithoutResult(_ -> {
            ingestionService.upsertChunk("ing-it-16", "FILE_DAT", ADMIN, List.of(detailed("P20141")));
            throw new IllegalStateException("rollback");
        })).hasMessage("rollback");

        assertThat(entries.findByAccession("P20141")).isEmpty();
        assertThat(eventsOf("P20141")).isEmpty();
        assertThat(ingestions.findById("ing-it-16")).isEmpty();
    }

    @Test
    void concurrentCompletionsWriteOneEvent() throws Exception {
        ingestionService.upsertChunk("ing-it-19", "FILE_DAT", ADMIN, List.of(protein("P20161").build()));
        var results = new CopyOnWriteArrayList<IngestionCompletion>();

        overlap(() -> results.add(completionService.complete("ing-it-19", ADMIN)),
                () -> results.add(completionService.complete("ing-it-19", ADMIN)));

        assertThat(results).hasSize(2);
        assertThat(results.getFirst()).isEqualTo(results.getLast());
        assertThat(completionEventsOf("ing-it-19")).isEqualTo(1);
    }

    @Test
    void completionWaitsForARunningChunkAndCountsIt() throws Exception {
        ingestionService.upsertChunk("ing-it-20", "FILE_DAT", ADMIN, List.of(protein("P20171").build()));
        var results = new CopyOnWriteArrayList<IngestionCompletion>();

        overlap(() -> ingestionService.upsertChunk("ing-it-20", "FILE_DAT", ADMIN, List.of(protein("P20172").build())),
                () -> results.add(completionService.complete("ing-it-20", ADMIN)));

        assertThat(results).extracting(IngestionCompletion::created).containsExactly(2L);
    }

    @Test
    void chunkThatOverlapsTheCompletionIsRolledBack() throws Exception {
        ingestionService.upsertChunk("ing-it-21", "FILE_DAT", ADMIN, List.of(protein("P20181").build()));

        overlap(() -> completionService.complete("ing-it-21", ADMIN),
                () -> assertThatThrownBy(() -> ingestionService.upsertChunk("ing-it-21", "FILE_DAT", ADMIN,
                        List.of(protein("P20182").build())))
                        .isInstanceOf(ConflictException.class));

        assertThat(entries.findByAccession("P20182")).isEmpty();
        assertThat(eventsOf("P20182")).isEmpty();
        assertThat(ingestions.findById("ing-it-21").orElseThrow().getCreatedCount()).isEqualTo(1);
    }

    @Test
    void rolledBackCompletionLeavesTheIngestionOpenAndWritesNoEvent() {
        ingestionService.upsertChunk("ing-it-22", "FILE_DAT", ADMIN, List.of(protein("P20191").build()));

        assertThatThrownBy(() -> transactions.executeWithoutResult(_ -> {
            completionService.complete("ing-it-22", ADMIN);
            throw new IllegalStateException("rollback");
        })).hasMessage("rollback");

        var ledger = ingestions.findById("ing-it-22").orElseThrow();
        assertThat(ledger.getStatus()).isEqualTo("IN_PROGRESS");
        assertThat(ledger.getCompletedAt()).isNull();
        assertThat(completionEventsOf("ing-it-22")).isZero();
    }

    @Test
    void mergeCountersCountCommittedChunksOnly() {
        var created = merged("created");
        var unchanged = merged("unchanged");

        ingestionService.upsertChunk("ing-it-23", "UNIPROT_API", ADMIN, List.of(protein("P20201").build()));
        assertThatThrownBy(() -> transactions.executeWithoutResult(_ -> {
            ingestionService.upsertChunk("ing-it-23", "UNIPROT_API", ADMIN, List.of(protein("P20202").build()));
            throw new IllegalStateException("rollback");
        })).hasMessage("rollback");
        completionService.complete("ing-it-23", ADMIN);
        assertThatThrownBy(() -> ingestionService.upsertChunk("ing-it-23", "UNIPROT_API", ADMIN,
                List.of(protein("P20201").build()))).isInstanceOf(ConflictException.class);

        assertThat(merged("created")).isEqualTo(created + 1);
        assertThat(merged("unchanged")).as("the chunk after the completion").isEqualTo(unchanged);
    }

    private double merged(String outcome) {
        return meters.find(CatalogMetrics.MERGED).tags("source_type", "UNIPROT_API", "outcome", outcome).counters()
                .stream().mapToDouble(counter -> counter.count()).sum();
    }

    private int completionEventsOf(String ingestionId) {
        return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM catalog_outbox WHERE aggregate_id = ?",
                Integer.class, ingestionId);
    }

    @Test
    void numberOfQueriesDoesNotDependOnTheChunkSize() {
        assertThat(queriesToReapply("Q21", 40)).isEqualTo(queriesToReapply("Q22", 4));
    }

    private long queriesToReapply(String prefix, int size) {
        var chunk = IntStream.range(0, size).mapToObj(i -> detailed(prefix + "%03d".formatted(i))).toList();
        ingestionService.upsertChunk("ing-it-17", "FILE_DAT", ADMIN, chunk);
        var statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        statistics.clear();
        assertThat(ingestionService.upsertChunk("ing-it-17", "FILE_DAT", ADMIN, chunk).unchanged()).isEqualTo(size);
        return statistics.getPrepareStatementCount();
    }

    private List<String> keywordsOf(String accession) {
        return jdbcTemplate.queryForList("""
                SELECT k.name FROM keyword k JOIN protein_keyword l ON l.keyword_id = k.id
                JOIN protein_entry p ON p.id = l.protein_id WHERE p.accession = ? ORDER BY k.name""",
                String.class, accession);
    }

    private List<String> eventsOf(String accession) {
        return jdbcTemplate.queryForList("""
                SELECT event_type || ' ' || aggregate_version || ' ' || (payload -> 'payload' ->> 'entryName')
                FROM catalog_outbox WHERE aggregate_id = ? ORDER BY id""", String.class, accession);
    }

    /**
     * Runs the second chunk while the transaction of the first one is still open, and commits the first one when the
     * second one waits for a lock.
     */
    private void overlap(Runnable first, Runnable second) throws Exception {
        var firstIsDone = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var firstChunk = CompletableFuture.runAsync(() -> transactions.executeWithoutResult(_ -> {
                first.run();
                firstIsDone.countDown();
                awaitBlockedSession();
            }), executor);
            var secondChunk = CompletableFuture.runAsync(() -> {
                try {
                    assertThat(firstIsDone.await(30, TimeUnit.SECONDS)).isTrue();
                } catch (InterruptedException e) {
                    throw new IllegalStateException(e);
                }
                second.run();
            }, executor);
            CompletableFuture.allOf(firstChunk, secondChunk).get(60, TimeUnit.SECONDS);
        }
    }

    private void awaitBlockedSession() {
        var deadline = System.nanoTime() + Duration.ofSeconds(20).toNanos();
        while (jdbcTemplate.queryForObject("SELECT COUNT(*) FROM pg_locks WHERE NOT granted", Integer.class) == 0) {
            assertThat(System.nanoTime()).as("the second chunk never waited").isLessThan(deadline);
            Thread.onSpinWait();
        }
    }
}
