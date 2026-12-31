package com.bioinformatics.geneservice.catalog.service;

import com.bioinformatics.gene.model.v1.CrossReferenceUpsert;
import com.bioinformatics.gene.model.v1.ProteinCommentUpsert;
import com.bioinformatics.gene.model.v1.ProteinEntryUpsert;
import com.bioinformatics.gene.model.v1.ProteinPublicationUpsert;
import com.bioinformatics.geneservice.catalog.entity.ProteinEntry;
import com.bioinformatics.geneservice.catalog.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Unit tests for {@link ProteinMergeService} — orchestration around the pure
 * {@link ProteinMergePolicy}: revision / ingestion bookkeeping, no-op persistence
 * skipping, and accession validation. Repositories are mocked; the policy is real.
 */
@ExtendWith(MockitoExtension.class)
class ProteinMergeServiceTest {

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
    private GoEvidenceStore goEvidence;

    private ProteinMergeService service;

    @BeforeEach
    void setUp() {
        service = new ProteinMergeService(
                new ProteinMergePolicy(),
                proteinEntryRepository,
                keywordRepository,
                goTermRepository,
                crossReferenceRepository,
                proteinCommentRepository,
                proteinPublicationRepository,
                goEvidence);
    }

    // ── helpers ───────────────────────────────────────────────────────────────

    private ProteinEntry existingEntry(Short entryVersion) {
        var entry = new ProteinEntry();
        entry.setId(1L);
        entry.setAccession("P12345");
        entry.setEntryName("EXISTING");
        entry.setEntryVersion(entryVersion);
        entry.setOrganismName("Homo sapiens");
        entry.setTaxid(9606);
        entry.setLength(500);
        entry.setEvidenceLevel((short) 3);
        entry.setReviewed(true);
        entry.setRevision(5L);
        return entry;
    }

    private void stubExisting(ProteinEntry existing) {
        when(proteinEntryRepository.findByAccession("P12345")).thenReturn(Optional.of(existing));
        when(crossReferenceRepository.findByProteinId(1L)).thenReturn(List.of());
        when(proteinCommentRepository.findByProteinId(1L)).thenReturn(List.of());
        when(proteinPublicationRepository.findByProteinId(1L)).thenReturn(List.of());
    }

    private void verifyNoSaves() {
        verify(proteinEntryRepository, never()).save(any());
        verify(keywordRepository, never()).saveAll(any());
        verify(goTermRepository, never()).saveAll(any());
        verify(crossReferenceRepository, never()).saveAll(any());
        verify(proteinCommentRepository, never()).saveAll(any());
        verify(proteinPublicationRepository, never()).saveAll(any());
    }

    // ── CREATED / UPDATED bookkeeping ─────────────────────────────────────────

    @Nested
    class MaterialChanges {

        @Test
        void created_incrementsRevisionFromZeroAndSetsLastIngestionId() {
            when(proteinEntryRepository.findByAccession("P12345")).thenReturn(Optional.empty());

            var incoming = ProteinEntryUpsert.builder()
                    .accession("P12345")
                    .entryName("NEW_PROT")
                    .organismName("Mus musculus")
                    .taxid(10090)
                    .length(300)
                    .evidenceLevel((short) 2)
                    .build();

            var result = service.merge("P12345", incoming, "ing-42");

            assertThat(result.action()).isEqualTo(MergeAction.CREATED);
            assertThat(result.mergedEntry().getRevision()).isEqualTo(1L);
            assertThat(result.mergedEntry().getLastIngestionId()).isEqualTo("ing-42");
            verify(proteinEntryRepository).save(result.mergedEntry());
        }

        @Test
        void updated_incrementsRevisionAndSetsLastIngestionId() {
            var existing = existingEntry((short) 5);
            stubExisting(existing);

            var incoming = ProteinEntryUpsert.builder()
                    .accession("P12345")
                    .entryName("UPDATED_NAME")
                    .build();

            var result = service.merge("P12345", incoming, "ing-43");

            assertThat(result.action()).isEqualTo(MergeAction.UPDATED);
            assertThat(result.mergedEntry().getRevision()).isEqualTo(6L);
            assertThat(result.mergedEntry().getLastIngestionId()).isEqualTo("ing-43");
            verify(proteinEntryRepository).save(existing);
        }

        @Test
        void updated_withNewTransientChildren_persistsThem() {
            var existing = existingEntry((short) 5);
            stubExisting(existing);

            var incoming = ProteinEntryUpsert.builder()
                    .accession("P12345")
                    .entryName("UPDATED_NAME")
                    .crossReferences(Set.of(new CrossReferenceUpsert("PDB", "1ABC", null, null)))
                    .comments(Set.of(new ProteinCommentUpsert("FUNCTION", "Does something")))
                    .publications(Set.of(new ProteinPublicationUpsert(null, "12345", null, null, "A Study", null)))
                    .build();

            var result = service.merge("P12345", incoming, "ing-44");

            assertThat(result.action()).isEqualTo(MergeAction.UPDATED);
            verify(crossReferenceRepository).saveAll(any());
            verify(proteinCommentRepository).saveAll(any());
            verify(proteinPublicationRepository).saveAll(any());
        }

        @Test
        void updated_withOnlyExistingTransientChildren_skipsTransientSaves() {
            var existing = existingEntry((short) 5);
            stubExisting(existing);

            var incoming = ProteinEntryUpsert.builder()
                    .accession("P12345")
                    .entryName("UPDATED_NAME")
                    .build();

            service.merge("P12345", incoming, "ing-45");

            verify(proteinEntryRepository).save(existing);
            verify(crossReferenceRepository, never()).saveAll(any());
            verify(proteinCommentRepository, never()).saveAll(any());
            verify(proteinPublicationRepository, never()).saveAll(any());
        }
    }

    // ── No-op outcomes skip persistence ───────────────────────────────────────

    @Nested
    class NoOpOutcomes {

        @Test
        void unchanged_skipsSaveAndLeavesRevisionAndIngestionIdUntouched() {
            var existing = existingEntry((short) 10);
            stubExisting(existing);

            var incoming = ProteinEntryUpsert.builder()
                    .accession("P12345")
                    .entryName("EXISTING")
                    .entryVersion((short) 10)
                    .organismName("Homo sapiens")
                    .taxid(9606)
                    .length(500)
                    .evidenceLevel((short) 3)
                    .reviewed(true)
                    .build();

            var result = service.merge("P12345", incoming, "ing-46");

            assertThat(result.action()).isEqualTo(MergeAction.UNCHANGED);
            assertThat(existing.getRevision()).isEqualTo(5L);
            assertThat(existing.getLastIngestionId()).isNull();
            verifyNoSaves();
        }

        @Test
        void stale_skipsSaveAndLeavesRevisionAndIngestionIdUntouched() {
            var existing = existingEntry((short) 10);
            stubExisting(existing);

            var incoming = ProteinEntryUpsert.builder()
                    .accession("P12345")
                    .entryVersion((short) 5)
                    .entryName("STALE_NAME")
                    .build();

            var result = service.merge("P12345", incoming, "ing-47");

            assertThat(result.action()).isEqualTo(MergeAction.STALE);
            assertThat(existing.getEntryName()).isEqualTo("EXISTING");
            assertThat(existing.getRevision()).isEqualTo(5L);
            assertThat(existing.getLastIngestionId()).isNull();
            verifyNoSaves();
        }
    }

    // ── Accession validation ──────────────────────────────────────────────────

    @Nested
    class AccessionValidation {

        @Test
        void mismatchedAccession_throwsBeforeLookup() {
            var incoming = ProteinEntryUpsert.builder()
                    .accession("P99999")
                    .build();

            assertThatThrownBy(() -> service.merge("P12345", incoming, "ing-48"))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("Accession mismatch")
                    .hasMessageContaining("P12345")
                    .hasMessageContaining("P99999");

            verifyNoInteractions(proteinEntryRepository);
        }

        @Test
        void nullIncomingAccession_throwsBeforeLookup() {
            var incoming = ProteinEntryUpsert.builder().build();

            assertThatThrownBy(() -> service.merge("P12345", incoming, "ing-49"))
                    .isInstanceOf(IllegalArgumentException.class);

            verifyNoInteractions(proteinEntryRepository);
        }
    }
}

