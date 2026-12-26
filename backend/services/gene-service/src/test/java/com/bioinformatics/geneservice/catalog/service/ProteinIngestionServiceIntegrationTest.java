package com.bioinformatics.geneservice.catalog.service;

import com.bioinformatics.gene.model.v1.*;
import com.bioinformatics.geneservice.catalog.repository.ProteinEntryRepository;
import com.bioinformatics.geneservice.catalog.repository.ProteinIngestionRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cache.CacheManager;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Integration tests for {@link ProteinIngestionService} against a real
 * PostgreSQL (Testcontainers): chunk transaction, outbox rows, ledger
 * counters, idempotent re-apply, and concurrent chunks on overlapping
 * accessions (no deadlock).
 */
@Testcontainers
@SpringBootTest(properties = "app.legacy-catalog.enabled=true")
class ProteinIngestionServiceIntegrationTest {

    @MockitoBean
    private CacheManager cacheManager;

    @Autowired
    private ProteinIngestionService ingestionService;

    @Autowired
    private ProteinEntryRepository entries;

    @Autowired
    private ProteinIngestionRepository ingestions;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private static final ObjectMapper JSON = new ObjectMapper();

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
                .goTerms(Set.of(new GoTermUpsert("GO:9000001", 'P', "Original description")))
                .features(Set.of(new ProteinFeatureUpsert("CHAIN", 1, 100, "Chain", null, null)))
                .hostOrganisms(Set.of(new HostOrganismUpsert(9606, "Homo sapiens")))
                .crossReferences(Set.of(new CrossReferenceUpsert("PDB", "1ABC", null, null)))
                .comments(Set.of(new ProteinCommentUpsert("FUNCTION", "Does something")))
                .publications(Set.of(new ProteinPublicationUpsert(null, "12345", null, null, "A Study", null)))
                .build();
    }

    @Test
    void chunkCreatesEntriesWritesOutboxRowsAndLedgerCounters() throws Exception {
        var result = ingestionService.upsertChunk("ing-it-1", "FILE_DAT",
                List.of(detailed("P20001"), protein("P20002").build()));

        assertThat(result.created()).isEqualTo(2);
        assertThat(result.updated()).isZero();

        var ledger = ingestions.findById("ing-it-1").orElseThrow();
        assertThat(ledger.getStatus()).isEqualTo("IN_PROGRESS");
        assertThat(ledger.getCreatedCount()).isEqualTo(2);
        assertThat(ledger.getSourceType()).isEqualTo("FILE_DAT");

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
        assertThat(payload.get("payload").get("accession").asText()).isEqualTo("P20001");
        assertThat(payload.get("payload").get("revision").asLong()).isEqualTo(1L);
        assertThat(texts(payload.get("payload").get("keywords"))).contains("Shared keyword");
        assertThat(texts(payload.get("payload").get("goTermIds"))).contains("GO:9000001");
        assertThat(texts(payload.get("payload").get("featureTypes"))).contains("CHAIN");
        assertThat(texts(payload.get("payload").get("crossReferenceSources"))).contains("PDB");
        assertThat(payload.get("payload").has("sequence")).isFalse();
    }

    @Test
    void reapplyingSameChunkIsNoOpAndWritesNoNewOutboxRows() {
        var chunk = List.of(detailed("P20011"));
        assertThat(ingestionService.upsertChunk("ing-it-2", "FILE_DAT", chunk).created()).isEqualTo(1);

        var replay = ingestionService.upsertChunk("ing-it-2", "FILE_DAT", chunk);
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
        ingestionService.upsertChunk("ing-it-3", "FILE_DAT",
                List.of(protein("P20021").build()));

        var result = ingestionService.upsertChunk("ing-it-3", "UNIPROT_API",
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
        ingestionService.upsertChunk("ing-it-4", "FILE_DAT",
                List.of(protein("P20031").entryVersion((short) 10).build()));

        var result = ingestionService.upsertChunk("ing-it-4", "FILE_DAT",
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
                    "ing-it-5a", "FILE_DAT",
                    accessions.stream().map(a -> protein(a).entryName("A_" + a).build()).toList()), executor);
            var reverse = CompletableFuture.runAsync(() -> ingestionService.upsertChunk(
                    "ing-it-5b", "FILE_DAT",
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
        var result = ingestionService.upsertChunk("ing-it-6", "FILE_DAT", List.of(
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
        ingestionService.upsertChunk("ing-it-7", "FILE_DAT", List.of(
                protein("P20061").keywords(List.of("Shared")).goTerms(Set.of(new GoTermUpsert("GO:9000002", 'P', "Desc"))).build(),
                protein("P20062").keywords(List.of("Shared")).goTerms(Set.of(new GoTermUpsert("GO:9000002", 'P', "Desc"))).build()));

        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM keyword WHERE name = 'Shared'", Integer.class))
                .isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM go_term WHERE go_id = 'GO:9000002'", Integer.class))
                .isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM protein_keyword WHERE keyword_id = (SELECT id FROM keyword WHERE name = 'Shared')", Integer.class))
                .isEqualTo(2);
    }
}
