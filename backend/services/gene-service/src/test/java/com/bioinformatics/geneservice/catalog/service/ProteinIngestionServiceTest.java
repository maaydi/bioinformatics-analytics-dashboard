package com.bioinformatics.geneservice.catalog.service;

import com.bioinformatics.gene.model.v1.*;
import com.bioinformatics.geneservice.catalog.entity.GoTerm;
import com.bioinformatics.geneservice.catalog.entity.Keyword;
import com.bioinformatics.geneservice.catalog.entity.ProteinEntry;
import com.bioinformatics.geneservice.catalog.entity.ProteinIngestion;
import com.bioinformatics.geneservice.catalog.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.PreparedStatementCallback;

import java.sql.PreparedStatement;
import java.time.Instant;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Unit tests for {@link ProteinIngestionService} — chunk transaction ordering
 * (lock → merge → batch write → outbox → counters), ledger registration,
 * per-item rejection, and shared-child resolution. Repositories are mocked;
 * the merge policy is real.
 */
@ExtendWith(MockitoExtension.class)
@SuppressWarnings("unchecked")
class ProteinIngestionServiceTest {

    @Mock
    private ProteinEntryRepository proteinEntryRepository;
    @Mock
    private KeywordRepository keywordRepository;
    @Mock
    private GoTermRepository goTermRepository;
    @Mock
    private CrossReferenceRepository crossReferenceRepository;
    @Mock
    private ProteinCommentRepository proteinCommentRepository;
    @Mock
    private ProteinPublicationRepository proteinPublicationRepository;
    @Mock
    private ProteinFeatureRepository proteinFeatureRepository;
    @Mock
    private HostOrganismRepository hostOrganismRepository;
    @Mock
    private ProteinIngestionRepository proteinIngestionRepository;
    @Mock
    private CatalogOutboxWriter outboxWriter;
    @Mock
    private JdbcTemplate jdbcTemplate;

    private ProteinIngestionService service;

    @BeforeEach
    void setUp() {
        service = new ProteinIngestionService(
                new ProteinMergePolicy(),
                proteinEntryRepository,
                keywordRepository,
                goTermRepository,
                crossReferenceRepository,
                proteinCommentRepository,
                proteinPublicationRepository,
                proteinFeatureRepository,
                hostOrganismRepository,
                proteinIngestionRepository,
                outboxWriter,
                jdbcTemplate);
        lenient().when(proteinIngestionRepository.findById("ing-1")).thenReturn(Optional.empty());
        lenient().when(proteinIngestionRepository.save(any(ProteinIngestion.class)))
                .thenAnswer(inv -> inv.getArgument(0));
        lenient().when(proteinEntryRepository.findByAccessionInForUpdate(anyList())).thenReturn(List.of());
        lenient().when(keywordRepository.findAllByNameIn(any())).thenReturn(List.of());
        lenient().when(goTermRepository.findAllByGoIdIn(any())).thenReturn(List.of());
    }

    // ── helpers ───────────────────────────────────────────────────────────────

    private ProteinEntryUpsert.ProteinEntryUpsertBuilder protein(String accession) {
        return ProteinEntryUpsert.builder()
                .accession(accession)
                .entryName(accession)
                .organismName("Homo sapiens")
                .taxid(9606)
                .length(100)
                .evidenceLevel((short) 1);
    }

    private ProteinEntry existingEntry(String accession, long id, Short entryVersion) {
        var entry = new ProteinEntry();
        entry.setId(id);
        entry.setAccession(accession);
        entry.setEntryName(accession);
        entry.setEntryVersion(entryVersion);
        entry.setOrganismName("Homo sapiens");
        entry.setTaxid(9606);
        entry.setLength(100);
        entry.setEvidenceLevel((short) 1);
        entry.setRevision(3L);
        return entry;
    }

    private void stubExisting(ProteinEntry... entries) {
        when(proteinEntryRepository.findByAccessionInForUpdate(anyList()))
                .thenReturn(List.of(entries));
        lenient().when(proteinFeatureRepository.findByProtein_IdIn(any())).thenReturn(List.of());
        lenient().when(hostOrganismRepository.findByProtein_IdIn(any())).thenReturn(List.of());
        lenient().when(crossReferenceRepository.findByProtein_IdIn(any())).thenReturn(List.of());
        lenient().when(proteinCommentRepository.findByProtein_IdIn(any())).thenReturn(List.of());
        lenient().when(proteinPublicationRepository.findByProtein_IdIn(any())).thenReturn(List.of());
    }

    // ── chunk counters & ledger ───────────────────────────────────────────────

    @Nested
    class ChunkCounters {

        @Test
        void newChunk_registersLedgerAndCountsCreated() {
            var result = service.upsertChunk("ing-1", "FILE_DAT",
                    List.of(protein("P10001").build(), protein("P10002").build()));

            assertThat(result.created()).isEqualTo(2);
            assertThat(result.updated()).isEqualTo(0);
            assertThat(result.unchanged()).isEqualTo(0);
            assertThat(result.stale()).isEqualTo(0);
            assertThat(result.rejected()).isEqualTo(0);
            assertThat(result.rejectedItems()).isEmpty();

            var saved = ArgumentCaptor.forClass(ProteinIngestion.class);
            verify(proteinIngestionRepository).save(saved.capture());
            assertThat(saved.getValue().getId()).isEqualTo("ing-1");
            assertThat(saved.getValue().getSourceType()).isEqualTo("FILE_DAT");
            assertThat(saved.getValue().getStatus()).isEqualTo("IN_PROGRESS");
            assertThat(saved.getValue().getCreatedCount()).isEqualTo(2);
        }

        @Test
        void existingIngestion_accumulatesCountersWithoutReRegistering() {
            var ledger = ProteinIngestion.builder()
                    .id("ing-1").sourceService("import-service").sourceType("FILE_DAT")
                    .createdCount(5).build();
            when(proteinIngestionRepository.findById("ing-1")).thenReturn(Optional.of(ledger));

            var result = service.upsertChunk("ing-1", "FILE_DAT", List.of(protein("P10001").build()));

            assertThat(result.created()).isEqualTo(1);
            assertThat(ledger.getCreatedCount()).isEqualTo(6);
            verify(proteinIngestionRepository, never()).save(any(ProteinIngestion.class));
        }

        @Test
        void mixedChunk_countsEachOutcome() {
            var updated = existingEntry("P10001", 1L, (short) 5);
            var unchanged = existingEntry("P10002", 2L, (short) 5);
            var stale = existingEntry("P10003", 3L, (short) 10);
            stubExisting(updated, unchanged, stale);

            var result = service.upsertChunk("ing-1", "FILE_DAT", List.of(
                    protein("P10001").entryName("RENAMED").build(),
                    protein("P10002").entryVersion((short) 5).build(),
                    protein("P10003").entryVersion((short) 4).entryName("STALE").build(),
                    protein("P10004").build()));

            assertThat(result.created()).isEqualTo(1);
            assertThat(result.updated()).isEqualTo(1);
            assertThat(result.unchanged()).isEqualTo(1);
            assertThat(result.stale()).isEqualTo(1);
            assertThat(result.rejected()).isEqualTo(0);
            assertThat(updated.getRevision()).isEqualTo(4L);
            assertThat(updated.getLastIngestionId()).isEqualTo("ing-1");
            assertThat(stale.getEntryName()).isEqualTo("P10003");
        }

        @Test
        void invalidItems_areRejectedIndividuallyWithoutAbortingChunk() {
            var result = service.upsertChunk("ing-1", "FILE_DAT", Arrays.asList(
                    protein("P10001").build(),
                    ProteinEntryUpsert.builder().accession("P10002").build(),
                    null,
                    protein("P10003").build()));

            assertThat(result.created()).isEqualTo(2);
            assertThat(result.rejected()).isEqualTo(2);
            assertThat(result.rejectedItems()).extracting(IngestionChunkResult.RejectedItem::itemIndex)
                    .containsExactly(1, 2);
            assertThat(result.rejectedItems().get(0).accession()).isEqualTo("P10002");
            assertThat(result.rejectedItems().get(0).reason()).contains("Entry name");
            assertThat(result.rejectedItems().get(1).reason()).isEqualTo("Entry is null");
        }

        @Test
        void emptyChunk_registersLedgerAndReturnsZeroCounters() {
            var result = service.upsertChunk("ing-1", "UNIPROT_API", List.of());

            assertThat(result.created()).isZero();
            assertThat(result.rejected()).isZero();
            verify(proteinEntryRepository, never()).findByAccessionInForUpdate(anyList());
            verify(outboxWriter, never()).writeEntryChanged(anyList(), any(), any(), any());
        }

        @Test
        void nullArguments_throw() {
            assertThatThrownBy(() -> service.upsertChunk(null, "FILE_DAT", List.of()))
                    .isInstanceOf(NullPointerException.class);
            assertThatThrownBy(() -> service.upsertChunk("ing-1", null, List.of()))
                    .isInstanceOf(NullPointerException.class);
            assertThatThrownBy(() -> service.upsertChunk("ing-1", "FILE_DAT", null))
                    .isInstanceOf(NullPointerException.class);
        }
    }

    // ── locking & batching ────────────────────────────────────────────────────

    @Nested
    class LockingAndBatching {

        @Test
        void takesAdvisoryLocksInAccessionOrderBeforeLockingRows() throws Exception {
            service.upsertChunk("ing-1", "FILE_DAT", List.of(
                    protein("P10003").build(),
                    protein("P10001").build(),
                    protein("P10002").build()));

            var callbacks = ArgumentCaptor.forClass(PreparedStatementCallback.class);
            verify(jdbcTemplate, org.mockito.Mockito.times(3))
                    .execute(eq("SELECT pg_advisory_xact_lock(hashtext(?))"), callbacks.capture());
            var bound = new ArrayList<String>();
            for (var callback : callbacks.getAllValues()) {
                var ps = org.mockito.Mockito.mock(PreparedStatement.class);
                callback.doInPreparedStatement(ps);
                var captor = ArgumentCaptor.forClass(String.class);
                verify(ps).setString(eq(1), captor.capture());
                bound.add(captor.getValue());
            }
            assertThat(bound).containsExactly("P10001", "P10002", "P10003");
        }

        @Test
        void locksExistingEntriesOnceInAccessionOrder() {
            var result = service.upsertChunk("ing-1", "FILE_DAT", List.of(
                    protein("P10003").build(),
                    protein("P10001").build(),
                    protein("P10002").build()));

            assertThat(result.created()).isEqualTo(3);
            var captor = ArgumentCaptor.forClass(List.class);
            verify(proteinEntryRepository).findByAccessionInForUpdate(captor.capture());
            assertThat(captor.getValue()).containsExactly("P10001", "P10002", "P10003");
        }

        @Test
        void batchWritesEntriesAndTransientChildrenOnce() {
            var result = service.upsertChunk("ing-1", "FILE_DAT", List.of(
                    protein("P10001")
                            .crossReferences(Set.of(new CrossReferenceUpsert("PDB", "1ABC", null, null)))
                            .comments(Set.of(new ProteinCommentUpsert("FUNCTION", "Does something")))
                            .publications(Set.of(new ProteinPublicationUpsert(null, "12345", null, null, "A Study", null)))
                            .features(Set.of(new ProteinFeatureUpsert("CHAIN", 1, 100, null, null, null)))
                            .hostOrganisms(Set.of(new HostOrganismUpsert(9606, "Homo sapiens")))
                            .build(),
                    protein("P10002").build()));

            assertThat(result.created()).isEqualTo(2);
            var entries = ArgumentCaptor.forClass(List.class);
            verify(proteinEntryRepository).saveAll(entries.capture());
            assertThat((List<ProteinEntry>) entries.getValue()).hasSize(2);
            verify(crossReferenceRepository).saveAll(any());
            verify(proteinCommentRepository).saveAll(any());
            verify(proteinPublicationRepository).saveAll(any());
        }

        @Test
        void sharedKeywordsAndGoTerms_areInsertedOncePerChunk() {
            service.upsertChunk("ing-1", "FILE_DAT", List.of(
                    protein("P10001")
                            .keywords(List.of("Shared"))
                            .goTerms(Set.of(new GoTermUpsert("GO:9000001", 'P', "Original")))
                            .build(),
                    protein("P10002")
                            .keywords(List.of("Shared", "Unique"))
                            .goTerms(Set.of(new GoTermUpsert("GO:9000001", 'P', "Original")))
                            .build()));

            var keywords = ArgumentCaptor.forClass(List.class);
            verify(keywordRepository).saveAll(keywords.capture());
            assertThat((List<Keyword>) keywords.getValue()).extracting(Keyword::getName)
                    .containsExactlyInAnyOrder("Shared", "Unique");
            var goTerms = ArgumentCaptor.forClass(List.class);
            verify(goTermRepository).saveAll(goTerms.capture());
            assertThat((List<GoTerm>) goTerms.getValue()).extracting(GoTerm::getGoId).containsExactly("GO:9000001");
        }

        @Test
        void sharedChildren_areReattachedOnlyToEntriesThatCarriedThem() {
            service.upsertChunk("ing-1", "FILE_DAT", List.of(
                    protein("P10001")
                            .keywords(List.of("OnlyFirst"))
                            .goTerms(Set.of(new GoTermUpsert("GO:9000003", 'P', "First only")))
                            .build(),
                    protein("P10002").build()));

            var entries = ArgumentCaptor.forClass(List.class);
            verify(proteinEntryRepository).saveAll(entries.capture());
            var saved = (List<ProteinEntry>) entries.getValue();
            var first = saved.stream().filter(e -> e.getAccession().equals("P10001")).findFirst().orElseThrow();
            var second = saved.stream().filter(e -> e.getAccession().equals("P10002")).findFirst().orElseThrow();
            assertThat(first.getKeywords()).extracting(Keyword::getName).containsExactly("OnlyFirst");
            assertThat(first.getGoTerms()).extracting(GoTerm::getGoId).containsExactly("GO:9000003");
            assertThat(second.getKeywords()).isEmpty();
            assertThat(second.getGoTerms()).isEmpty();
        }

        @Test
        void existingSharedRows_areReusedNotReinserted() {
            var storedKeyword = new Keyword();
            storedKeyword.setId(7);
            storedKeyword.setName("Shared");
            when(keywordRepository.findAllByNameIn(any())).thenReturn(List.of(storedKeyword));

            service.upsertChunk("ing-1", "FILE_DAT",
                    List.of(protein("P10001").keywords(List.of("Shared")).build()));

            verify(keywordRepository, never()).saveAll(any());
            var entries = ArgumentCaptor.forClass(List.class);
            verify(proteinEntryRepository).saveAll(entries.capture());
            var entry = ((List<ProteinEntry>) entries.getValue()).getFirst();
            assertThat(entry.getKeywords()).containsExactly(storedKeyword);
        }
    }

    // ── outbox ────────────────────────────────────────────────────────────────

    @Nested
    class Outbox {

        @Test
        void materialChanges_writeOneOutboxBatchPerEventType() {
            var updated = existingEntry("P10001", 1L, (short) 5);
            stubExisting(updated);

            service.upsertChunk("ing-1", "FILE_DAT", List.of(
                    protein("P10001").entryName("RENAMED").build(),
                    protein("P10002").build()));

            var createdCaptor = ArgumentCaptor.forClass(List.class);
            verify(outboxWriter).writeEntryChanged(createdCaptor.capture(),
                    eq(CatalogOutboxWriter.EVENT_CREATED), any(), any(Instant.class));
            assertThat((List<ProteinEntry>) createdCaptor.getValue()).extracting(ProteinEntry::getAccession)
                    .containsExactly("P10002");
            assertThat((List<ProteinEntry>) createdCaptor.getValue()).extracting(ProteinEntry::getRevision)
                    .containsExactly(1L);

            var updatedCaptor = ArgumentCaptor.forClass(List.class);
            verify(outboxWriter).writeEntryChanged(updatedCaptor.capture(),
                    eq(CatalogOutboxWriter.EVENT_UPDATED), any(), any(Instant.class));
            assertThat((List<ProteinEntry>) updatedCaptor.getValue()).extracting(ProteinEntry::getAccession)
                    .containsExactly("P10001");
            assertThat((List<ProteinEntry>) updatedCaptor.getValue()).extracting(ProteinEntry::getRevision)
                    .containsExactly(4L);
        }

        @Test
        void noOpOutcomes_writeNoOutboxRows() {
            var unchanged = existingEntry("P10002", 2L, (short) 5);
            var stale = existingEntry("P10003", 3L, (short) 10);
            stubExisting(unchanged, stale);

            service.upsertChunk("ing-1", "FILE_DAT", List.of(
                    protein("P10002").entryVersion((short) 5).build(),
                    protein("P10003").entryVersion((short) 4).build()));

            verify(outboxWriter).writeEntryChanged(eq(List.of()),
                    eq(CatalogOutboxWriter.EVENT_CREATED), any(), any(Instant.class));
            verify(outboxWriter).writeEntryChanged(eq(List.of()),
                    eq(CatalogOutboxWriter.EVENT_UPDATED), any(), any(Instant.class));
            verify(proteinEntryRepository, never()).saveAll(any());
        }

        @Test
        void persistFailure_propagatesAndWritesNoOutboxRows() {
            org.mockito.Mockito.doThrow(new IllegalStateException("db down"))
                    .when(proteinEntryRepository).saveAll(anyList());

            assertThatThrownBy(() -> service.upsertChunk("ing-1", "FILE_DAT",
                    List.of(protein("P10001").build())))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage("db down");

            // The chunk transaction rolls back, so the outbox write (which runs
            // after the batch write) must never be reached.
            verify(outboxWriter, never()).writeEntryChanged(anyList(), any(), any(), any());
        }
    }
}

