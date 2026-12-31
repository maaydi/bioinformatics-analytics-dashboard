package com.bioinformatics.geneservice.catalog.service;

import com.bioinformatics.gene.model.v1.*;
import com.bioinformatics.gene.model.v1.event.CatalogActor;
import com.bioinformatics.geneservice.catalog.entity.ProteinEntry;
import com.bioinformatics.geneservice.catalog.repository.*;
import jakarta.validation.Validation;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Unit tests for {@link ProteinIngestionService} — chunk transaction ordering
 * (lock → merge → batch write → outbox → counters), ledger registration, and
 * per-item rejection. Repositories and the shared-term resolver are mocked;
 * the merge policy and the validator are real.
 */
@ExtendWith(MockitoExtension.class)
@SuppressWarnings("unchecked")
class ProteinIngestionServiceTest {

    @Mock
    private ProteinEntryRepository proteinEntryRepository;
    @Mock
    private SharedTermResolver sharedTerms;
    @Mock
    private GoEvidenceStore goEvidence;
    @Mock
    private CrossReferenceRepository crossReferenceRepository;
    @Mock
    private ProteinCommentRepository proteinCommentRepository;
    @Mock
    private ProteinPublicationRepository proteinPublicationRepository;
    @Mock
    private ProteinIngestionRepository proteinIngestionRepository;
    @Mock
    private CatalogOutboxWriter outboxWriter;
    @Mock
    private JdbcTemplate jdbcTemplate;

    private static final CatalogActor ADMIN = new CatalogActor("42", "USER", "import-service");

    private ProteinIngestionService service;
    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();

    @BeforeEach
    void setUp() {
        service = new ProteinIngestionService(
                new ProteinUpsertValidator(Validation.buildDefaultValidatorFactory().getValidator()),
                new ProteinMergePolicy(),
                sharedTerms,
                goEvidence,
                proteinEntryRepository,
                crossReferenceRepository,
                proteinCommentRepository,
                proteinPublicationRepository,
                proteinIngestionRepository,
                outboxWriter,
                jdbcTemplate,
                new CatalogMetrics(meters));
        lenient().when(proteinEntryRepository.findByAccessionInForUpdate(anyList())).thenReturn(List.of());
        lenient().when(proteinIngestionRepository.addCounts(any(), anyInt(), anyInt(), anyInt(), anyInt(), anyInt()))
                .thenReturn(1);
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
        lenient().when(crossReferenceRepository.findByProtein_IdIn(any())).thenReturn(List.of());
        lenient().when(proteinCommentRepository.findByProtein_IdIn(any())).thenReturn(List.of());
        lenient().when(proteinPublicationRepository.findByProtein_IdIn(any())).thenReturn(List.of());
    }

    // ── chunk counters & ledger ───────────────────────────────────────────────

    @Nested
    class ChunkCounters {

        @Test
        void newChunk_registersLedgerAndCountsCreated() {
            var result = service.upsertChunk("ing-1", "FILE_DAT", ADMIN,
                    List.of(protein("P10001").build(), protein("P10002").build()));

            assertThat(result.created()).isEqualTo(2);
            assertThat(result.updated()).isEqualTo(0);
            assertThat(result.unchanged()).isEqualTo(0);
            assertThat(result.stale()).isEqualTo(0);
            assertThat(result.rejected()).isEqualTo(0);
            assertThat(result.rejectedItems()).isEmpty();

            var order = inOrder(proteinIngestionRepository, proteinEntryRepository, outboxWriter);
            order.verify(proteinIngestionRepository).register("ing-1", "import-service", "FILE_DAT", "42");
            order.verify(proteinEntryRepository).saveAll(anyList());
            order.verify(outboxWriter).writeEntryChanged(anyList(), eq(CatalogOutboxWriter.EVENT_CREATED),
                    any(), eq(ADMIN), any(Instant.class));
            order.verify(proteinIngestionRepository).addCounts("ing-1", 2, 0, 0, 0, 0);
        }

        @Test
        void mixedChunk_countsEachOutcome() {
            var updated = existingEntry("P10001", 1L, (short) 5);
            var unchanged = existingEntry("P10002", 2L, (short) 5);
            var stale = existingEntry("P10003", 3L, (short) 10);
            stubExisting(updated, unchanged, stale);

            var result = service.upsertChunk("ing-1", "FILE_DAT", ADMIN, List.of(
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
            verify(proteinIngestionRepository).addCounts("ing-1", 1, 1, 1, 1, 0);
            assertThat(meters.get(CatalogMetrics.MERGED).tag("source_type", "FILE_DAT").counters())
                    .extracting(counter -> counter.getId().getTag("outcome"), counter -> counter.count())
                    .containsExactlyInAnyOrder(tuple("created", 1.0), tuple("updated", 1.0), tuple("unchanged", 1.0),
                            tuple("stale", 1.0), tuple("rejected", 0.0));
        }

        @Test
        void storedEntry_acceptsAnItemWithoutTheValuesOfANewEntry() {
            var stored = existingEntry("P10001", 1L, (short) 5);
            stubExisting(stored);

            var result = service.upsertChunk("ing-1", "FILE_DAT", ADMIN, List.of(
                    ProteinEntryUpsert.builder().accession("P10001").proteinFullName("Kinase").build()));

            assertThat(result.updated()).isEqualTo(1);
            assertThat(stored.getProteinFullName()).isEqualTo("Kinase");
            assertThat(stored.getOrganismName()).isEqualTo("Homo sapiens");
        }

        @Test
        void serviceActor_isNotRecordedAsInitiatingUser() {
            service.upsertChunk("ing-1", "FILE_DAT",
                    new CatalogActor("import-service", "SERVICE", "import-service"), List.of());

            verify(proteinIngestionRepository).register("ing-1", "import-service", "FILE_DAT", null);
        }

        @Test
        void invalidItems_areRejectedIndividuallyWithoutAbortingChunk() {
            var result = service.upsertChunk("ing-1", "FILE_DAT", ADMIN, Arrays.asList(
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
            var result = service.upsertChunk("ing-1", "UNIPROT_API", ADMIN, List.of());

            assertThat(result.created()).isZero();
            assertThat(result.rejected()).isZero();
            verify(proteinEntryRepository, never()).findByAccessionInForUpdate(anyList());
            verify(outboxWriter, never()).writeEntryChanged(anyList(), any(), any(), any(), any());
        }

        @Test
        void nullArguments_throw() {
            assertThatThrownBy(() -> service.upsertChunk(null, "FILE_DAT", ADMIN, List.of()))
                    .isInstanceOf(NullPointerException.class);
            assertThatThrownBy(() -> service.upsertChunk("ing-1", null, ADMIN, List.of()))
                    .isInstanceOf(NullPointerException.class);
            assertThatThrownBy(() -> service.upsertChunk("ing-1", "FILE_DAT", null, List.of()))
                    .isInstanceOf(NullPointerException.class);
            assertThatThrownBy(() -> service.upsertChunk("ing-1", "FILE_DAT", ADMIN, null))
                    .isInstanceOf(NullPointerException.class);
        }
    }

    // ── locking & batching ────────────────────────────────────────────────────

    @Nested
    class LockingAndBatching {

        @Test
        void takesAdvisoryLocksInAccessionOrderBeforeLockingRows() throws Exception {
            service.upsertChunk("ing-1", "FILE_DAT", ADMIN, List.of(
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
            var result = service.upsertChunk("ing-1", "FILE_DAT", ADMIN, List.of(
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
            var result = service.upsertChunk("ing-1", "FILE_DAT", ADMIN, List.of(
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
    }

    // ── outbox ────────────────────────────────────────────────────────────────

    @Nested
    class Outbox {

        @Test
        void materialChanges_writeOneOutboxBatchPerEventType() {
            var updated = existingEntry("P10001", 1L, (short) 5);
            stubExisting(updated);

            service.upsertChunk("ing-1", "FILE_DAT", ADMIN, List.of(
                    protein("P10001").entryName("RENAMED").build(),
                    protein("P10002").build()));

            var createdCaptor = ArgumentCaptor.forClass(List.class);
            verify(outboxWriter).writeEntryChanged(createdCaptor.capture(),
                    eq(CatalogOutboxWriter.EVENT_CREATED), any(), any(), any(Instant.class));
            assertThat((List<ProteinEntry>) createdCaptor.getValue()).extracting(ProteinEntry::getAccession)
                    .containsExactly("P10002");
            assertThat((List<ProteinEntry>) createdCaptor.getValue()).extracting(ProteinEntry::getRevision)
                    .containsExactly(1L);

            var updatedCaptor = ArgumentCaptor.forClass(List.class);
            verify(outboxWriter).writeEntryChanged(updatedCaptor.capture(),
                    eq(CatalogOutboxWriter.EVENT_UPDATED), any(), any(), any(Instant.class));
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

            service.upsertChunk("ing-1", "FILE_DAT", ADMIN, List.of(
                    protein("P10002").entryVersion((short) 5).build(),
                    protein("P10003").entryVersion((short) 4).build()));

            verify(outboxWriter).writeEntryChanged(eq(List.of()),
                    eq(CatalogOutboxWriter.EVENT_CREATED), any(), any(), any(Instant.class));
            verify(outboxWriter).writeEntryChanged(eq(List.of()),
                    eq(CatalogOutboxWriter.EVENT_UPDATED), any(), any(), any(Instant.class));
            verify(proteinEntryRepository, never()).saveAll(any());
        }

        @Test
        void persistFailure_propagatesAndWritesNoOutboxRows() {
            org.mockito.Mockito.doThrow(new IllegalStateException("db down"))
                    .when(proteinEntryRepository).saveAll(anyList());

            assertThatThrownBy(() -> service.upsertChunk("ing-1", "FILE_DAT", ADMIN,
                    List.of(protein("P10001").build())))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage("db down");

            // The chunk transaction rolls back, so the outbox write (which runs
            // after the batch write) must never be reached.
            verify(outboxWriter, never()).writeEntryChanged(anyList(), any(), any(), any(), any());
        }
    }
}

