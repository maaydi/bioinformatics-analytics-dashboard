package com.bioinformatics.geneservice.catalog.service;

import com.bioinformatics.gene.model.v1.*;
import com.bioinformatics.geneservice.catalog.entity.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit tests for {@link ProteinMergePolicy} — the pure §3.2 merge semantics.
 * No Spring context, no I/O.
 */
class ProteinMergePolicyTest {

    private ProteinMergePolicy policy;

    @BeforeEach
    void setUp() {
        policy = new ProteinMergePolicy();
    }

    // ── helpers ───────────────────────────────────────────────────────────────

    private ProteinEntry existingEntry(Short entryVersion) {
        var e = new ProteinEntry();
        e.setId(1L);
        e.setAccession("P12345");
        e.setEntryName("EXISTING");
        e.setEntryVersion(entryVersion);
        e.setOrganismName("Homo sapiens");
        e.setTaxid(9606);
        e.setLength(500);
        e.setEvidenceLevel((short) 3);
        e.setReviewed(true);
        e.setRevision(5L);
        return e;
    }

    private ProteinEntryUpsert upsert(Short entryVersion) {
        return ProteinEntryUpsert.builder()
                .accession("P12345")
                .entryVersion(entryVersion)
                .build();
    }

    // ── CREATED ───────────────────────────────────────────────────────────────

    @Nested
    class Created {

        @Test
        void newAccession_returnsCreated() {
            var incoming = ProteinEntryUpsert.builder()
                    .accession("P12345")
                    .entryName("NEW_PROT")
                    .organismName("Mus musculus")
                    .taxid(10090)
                    .length(300)
                    .evidenceLevel((short) 2)
                    .build();

            var result = policy.merge(null, incoming);

            assertThat(result.action()).isEqualTo(MergeAction.CREATED);
            assertThat(result.mergedEntry().getAccession()).isEqualTo("P12345");
            assertThat(result.mergedEntry().getEntryName()).isEqualTo("NEW_PROT");
            assertThat(result.mergedEntry().getOrganismName()).isEqualTo("Mus musculus");
        }

        @Test
        void newAccession_withKeywords_returnsNewKeywords() {
            var incoming = ProteinEntryUpsert.builder()
                    .accession("P12345")
                    .keywords(List.of("Enzyme", "Membrane"))
                    .build();

            var result = policy.merge(null, incoming);

            assertThat(result.action()).isEqualTo(MergeAction.CREATED);
            assertThat(result.newKeywords()).hasSize(2);
            assertThat(result.newKeywords()).extracting(Keyword::getName)
                    .containsExactlyInAnyOrder("Enzyme", "Membrane");
        }

        @Test
        void newAccession_withGoTerms_returnsNewGoTerms() {
            var incoming = ProteinEntryUpsert.builder()
                    .accession("P12345")
                    .goTerms(Set.of(
                            new GoTermUpsert("GO:0005575", 'C', "cellular component", null)
                    ))
                    .build();

            var result = policy.merge(null, incoming);

            assertThat(result.action()).isEqualTo(MergeAction.CREATED);
            assertThat(result.newGoTerms()).hasSize(1);
            assertThat(result.newGoTerms().getFirst().getGoId()).isEqualTo("GO:0005575");
        }
    }

    // ── STALE ─────────────────────────────────────────────────────────────────

    @Nested
    class Stale {

        @Test
        void lowerEntryVersion_returnsStale() {
            var existing = existingEntry((short) 10);
            var incoming = upsert((short) 5);

            var result = policy.merge(existing, incoming);

            assertThat(result.action()).isEqualTo(MergeAction.STALE);
            // entry must be unmodified
            assertThat(existing.getEntryName()).isEqualTo("EXISTING");
        }

        @Test
        void equalEntryVersion_isNotStale() {
            var existing = existingEntry((short) 10);
            var incoming = ProteinEntryUpsert.builder()
                    .accession("P12345")
                    .entryVersion((short) 10)
                    .entryName("ENRICHED")
                    .build();

            var result = policy.merge(existing, incoming);

            assertThat(result.action()).isEqualTo(MergeAction.UPDATED);
            assertThat(existing.getEntryName()).isEqualTo("ENRICHED");
        }

        @Test
        void higherEntryVersion_isNotStale() {
            var existing = existingEntry((short) 5);
            var incoming = ProteinEntryUpsert.builder()
                    .accession("P12345")
                    .entryVersion((short) 10)
                    .entryName("NEWER")
                    .build();

            var result = policy.merge(existing, incoming);

            assertThat(result.action()).isEqualTo(MergeAction.UPDATED);
        }

        @Test
        void nullIncomingVersion_isNotStale() {
            var existing = existingEntry((short) 10);
            var incoming = upsert(null);
            incoming = ProteinEntryUpsert.builder()
                    .accession("P12345")
                    .entryName("LIGHT")
                    .build();

            var result = policy.merge(existing, incoming);

            assertThat(result.action()).isEqualTo(MergeAction.UPDATED);
        }
    }

    // ── UNCHANGED (idempotent re-apply) ──────────────────────────────────────

    @Nested
    class Unchanged {

        @Test
        void identicalPayload_returnsUnchanged() {
            var existing = existingEntry((short) 10);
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

            var result = policy.merge(existing, incoming);

            assertThat(result.action()).isEqualTo(MergeAction.UNCHANGED);
        }

        @Test
        void nullFields_doNotEraseStoredValues() {
            var existing = existingEntry((short) 10);
            var incoming = ProteinEntryUpsert.builder()
                    .accession("P12345")
                    .build(); // all other fields null

            var result = policy.merge(existing, incoming);

            assertThat(result.action()).isEqualTo(MergeAction.UNCHANGED);
            assertThat(existing.getEntryName()).isEqualTo("EXISTING");
            assertThat(existing.getOrganismName()).isEqualTo("Homo sapiens");
        }
    }

    // ── UPDATED — scalar merge ────────────────────────────────────────────────

    @Nested
    class ScalarMerge {

        @Test
        void presentField_overwritesStored() {
            var existing = existingEntry((short) 5);
            var incoming = ProteinEntryUpsert.builder()
                    .accession("P12345")
                    .entryName("UPDATED_NAME")
                    .build();

            var result = policy.merge(existing, incoming);

            assertThat(result.action()).isEqualTo(MergeAction.UPDATED);
            assertThat(existing.getEntryName()).isEqualTo("UPDATED_NAME");
        }

        @Test
        void absentField_keepsStored() {
            var existing = existingEntry((short) 5);
            var incoming = ProteinEntryUpsert.builder()
                    .accession("P12345")
                    .entryName("NEW_NAME")
                    .build(); // organismName not set

            policy.merge(existing, incoming);

            assertThat(existing.getOrganismName()).isEqualTo("Homo sapiens");
        }

        @Test
        void arrayField_overwritesWhenDifferent() {
            var existing = existingEntry((short) 5);
            existing.setGeneNameSynonyms(new String[]{"SYN1"});
            var incoming = ProteinEntryUpsert.builder()
                    .accession("P12345")
                    .geneNameSynonyms(new String[]{"SYN1", "SYN2"})
                    .build();

            var result = policy.merge(existing, incoming);

            assertThat(result.action()).isEqualTo(MergeAction.UPDATED);
            assertThat(existing.getGeneNameSynonyms()).containsExactly("SYN1", "SYN2");
        }

        @Test
        void arrayField_sameValues_returnsUnchanged() {
            var existing = existingEntry((short) 5);
            existing.setGeneNameSynonyms(new String[]{"SYN1"});
            var incoming = ProteinEntryUpsert.builder()
                    .accession("P12345")
                    .geneNameSynonyms(new String[]{"SYN1"})
                    .build();

            var result = policy.merge(existing, incoming);

            assertThat(result.action()).isEqualTo(MergeAction.UNCHANGED);
        }
    }

    // ── UPDATED — child collection merge ─────────────────────────────────────

    @Nested
    class ChildMerge {

        @Test
        void newKeyword_isAdded() {
            var existing = existingEntry((short) 5);
            var incoming = ProteinEntryUpsert.builder()
                    .accession("P12345")
                    .keywords(List.of("NewKeyword"))
                    .build();

            var result = policy.merge(existing, incoming);

            assertThat(result.action()).isEqualTo(MergeAction.UPDATED);
            assertThat(result.newKeywords()).hasSize(1);
            assertThat(result.newKeywords().getFirst().getName()).isEqualTo("NewKeyword");
        }

        @Test
        void existingKeyword_isNotDuplicated() {
            var existing = existingEntry((short) 5);
            Keyword kw = new Keyword();
            kw.setId(1);
            kw.setName("Existing");
            existing.getKeywords().add(kw);

            var incoming = ProteinEntryUpsert.builder()
                    .accession("P12345")
                    .keywords(List.of("Existing"))
                    .build();

            var result = policy.merge(existing, incoming);

            assertThat(result.action()).isEqualTo(MergeAction.UNCHANGED);
            assertThat(result.newKeywords()).isEmpty();
        }

        @Test
        void newGoTerm_isAdded() {
            var existing = existingEntry((short) 5);
            var incoming = ProteinEntryUpsert.builder()
                    .accession("P12345")
                    .goTerms(Set.of(
                            new GoTermUpsert("GO:0008150", 'B', "biological process", null)
                    ))
                    .build();

            var result = policy.merge(existing, incoming);

            assertThat(result.action()).isEqualTo(MergeAction.UPDATED);
            assertThat(result.newGoTerms()).hasSize(1);
        }

        @Test
        void existingGoTerm_mergesDescription() {
            var existing = existingEntry((short) 5);
            GoTerm gt = new GoTerm();
            gt.setId(1);
            gt.setGoId("GO:0008150");
            gt.setAspect('B');
            gt.setDescription("old description");
            existing.getGoTerms().add(gt);

            var incoming = ProteinEntryUpsert.builder()
                    .accession("P12345")
                    .goTerms(Set.of(
                            new GoTermUpsert("GO:0008150", 'B', "new description", null)
                    ))
                    .build();

            var result = policy.merge(existing, incoming);

            assertThat(result.action()).isEqualTo(MergeAction.UPDATED);
            assertThat(gt.getDescription()).isEqualTo("new description");
            assertThat(result.newGoTerms()).isEmpty();
        }

        @Test
        void newFeature_isAdded() {
            var existing = existingEntry((short) 5);
            var incoming = ProteinEntryUpsert.builder()
                    .accession("P12345")
                    .features(Set.of(
                            new ProteinFeatureUpsert("CHAIN", 1, 100, "main chain", null, null)
                    ))
                    .build();

            var result = policy.merge(existing, incoming);

            assertThat(result.action()).isEqualTo(MergeAction.UPDATED);
            assertThat(existing.getFeatures()).hasSize(1);
            assertThat(existing.getFeatures().iterator().next().getFeatureType()).isEqualTo("CHAIN");
        }

        @Test
        void newCrossReference_isAdded() {
            var existing = existingEntry((short) 5);
            var incoming = ProteinEntryUpsert.builder()
                    .accession("P12345")
                    .crossReferences(Set.of(
                            new CrossReferenceUpsert("PDB", "1ABC", null, null)
                    ))
                    .build();

            var result = policy.merge(existing, incoming);

            assertThat(result.action()).isEqualTo(MergeAction.UPDATED);
            assertThat(existing.getCrossReferences()).hasSize(1);
        }

        @Test
        void newHostOrganism_isAdded() {
            var existing = existingEntry((short) 5);
            var incoming = ProteinEntryUpsert.builder()
                    .accession("P12345")
                    .hostOrganisms(Set.of(
                            new HostOrganismUpsert(10090, "Mus musculus")
                    ))
                    .build();

            var result = policy.merge(existing, incoming);

            assertThat(result.action()).isEqualTo(MergeAction.UPDATED);
            assertThat(existing.getHostOrganisms()).hasSize(1);
        }

        @Test
        void newComment_isAdded() {
            var existing = existingEntry((short) 5);
            var incoming = ProteinEntryUpsert.builder()
                    .accession("P12345")
                    .comments(Set.of(
                            new ProteinCommentUpsert("FUNCTION", "Does something")
                    ))
                    .build();

            var result = policy.merge(existing, incoming);

            assertThat(result.action()).isEqualTo(MergeAction.UPDATED);
            assertThat(existing.getComments()).hasSize(1);
        }

        @Test
        void newPublication_isAdded() {
            var existing = existingEntry((short) 5);
            var incoming = ProteinEntryUpsert.builder()
                    .accession("P12345")
                    .publications(Set.of(
                            new ProteinPublicationUpsert(null, "12345", null, null, "A Study", null)
                    ))
                    .build();

            var result = policy.merge(existing, incoming);

            assertThat(result.action()).isEqualTo(MergeAction.UPDATED);
            assertThat(existing.getPublications()).hasSize(1);
        }

        @Test
        void emptyCollections_doNotCauseChange() {
            var existing = existingEntry((short) 5);
            var incoming = ProteinEntryUpsert.builder()
                    .accession("P12345")
                    .keywords(List.of())
                    .goTerms(Set.of())
                    .features(Set.of())
                    .build();

            var result = policy.merge(existing, incoming);

            assertThat(result.action()).isEqualTo(MergeAction.UNCHANGED);
        }
    }

    // ── Publication natural key fallback chain (§4.12) ───────────────────────
    //
    // pubKey(): pubmedId -> doi -> citation hash of (authors, title, journal).
    // There is no stored citationHash field; the third level is derived from
    // those three fields. A match at any level merges into the existing row
    // (last-writer-wins on present fields) instead of inserting a duplicate.

    @Nested
    class PublicationNaturalKeyFallback {

        private ProteinPublication storedPublication(Short refNumber, String pubmedId, String doi,
                                                     String authors, String title, String journal) {
            var pub = new ProteinPublication();
            pub.setId(1L);
            pub.setRefNumber(refNumber);
            pub.setPubmedId(pubmedId);
            pub.setDoi(doi);
            pub.setAuthors(authors);
            pub.setTitle(title);
            pub.setJournal(journal);
            return pub;
        }

        private ProteinEntry entryWithPublication(ProteinPublication pub) {
            var existing = existingEntry((short) 5);
            existing.getPublications().add(pub);
            return existing;
        }

        private ProteinEntryUpsert upsertWithPublication(ProteinPublicationUpsert pub) {
            return ProteinEntryUpsert.builder()
                    .accession("P12345")
                    .publications(Set.of(pub))
                    .build();
        }

        @Test
        void pubmedId_match_mergesIntoExistingInsteadOfDuplicating() {
            // Stored row has no doi/citation data; only pubmedId identifies it.
            var stored = storedPublication((short) 1, "12345", null, null, null, null);
            var existing = entryWithPublication(stored);

            var result = policy.merge(existing, upsertWithPublication(
                    new ProteinPublicationUpsert((short) 2, "12345", "10.1000/xyz", "Doe J", "A Study", "Nature")));

            assertThat(result.action()).isEqualTo(MergeAction.UPDATED);
            assertThat(existing.getPublications()).hasSize(1);
            assertThat(stored.getRefNumber()).isEqualTo((short) 2);
            assertThat(stored.getDoi()).isEqualTo("10.1000/xyz");
            assertThat(stored.getAuthors()).isEqualTo("Doe J");
            assertThat(stored.getTitle()).isEqualTo("A Study");
            assertThat(stored.getJournal()).isEqualTo("Nature");
        }

        @Test
        void pubmedId_match_ignoresDifferingDoiAndCitationFields() {
            // pubmedId wins over doi/citation: a different doi must not create a second row.
            var stored = storedPublication((short) 1, "12345", "10.1000/old", "Doe J", "Old Title", "Cell");
            var existing = entryWithPublication(stored);

            var result = policy.merge(existing, upsertWithPublication(
                    new ProteinPublicationUpsert(null, "12345", "10.1000/new", "Smith A", "New Title", "Nature")));

            assertThat(result.action()).isEqualTo(MergeAction.UPDATED);
            assertThat(existing.getPublications()).hasSize(1);
            assertThat(stored.getDoi()).isEqualTo("10.1000/new");
            assertThat(stored.getAuthors()).isEqualTo("Smith A");
            assertThat(stored.getTitle()).isEqualTo("New Title");
            assertThat(stored.getJournal()).isEqualTo("Nature");
        }

        @Test
        void pubmedId_match_withIdenticalValues_isUnchanged() {
            var stored = storedPublication((short) 1, "12345", "10.1000/xyz", "Doe J", "A Study", "Nature");
            var existing = entryWithPublication(stored);

            var result = policy.merge(existing, upsertWithPublication(
                    new ProteinPublicationUpsert((short) 1, "12345", "10.1000/xyz", "Doe J", "A Study", "Nature")));

            assertThat(result.action()).isEqualTo(MergeAction.UNCHANGED);
            assertThat(existing.getPublications()).hasSize(1);
        }

        @Test
        void doi_match_whenPubmedIdAbsent_mergesIntoExisting() {
            var stored = storedPublication((short) 1, null, "10.1000/xyz", "Doe J", "Old Title", "Cell");
            var existing = entryWithPublication(stored);

            var result = policy.merge(existing, upsertWithPublication(
                    new ProteinPublicationUpsert((short) 2, null, "10.1000/xyz", "Doe J", "New Title", "Nature")));

            assertThat(result.action()).isEqualTo(MergeAction.UPDATED);
            assertThat(existing.getPublications()).hasSize(1);
            assertThat(stored.getRefNumber()).isEqualTo((short) 2);
            assertThat(stored.getTitle()).isEqualTo("New Title");
            assertThat(stored.getJournal()).isEqualTo("Nature");
        }

        @Test
        void doi_match_ignoresDifferingCitationFields() {
            // doi wins over the citation hash: different authors/title/journal must not duplicate.
            var stored = storedPublication((short) 1, null, "10.1000/xyz", "Doe J", "Old Title", "Cell");
            var existing = entryWithPublication(stored);

            var result = policy.merge(existing, upsertWithPublication(
                    new ProteinPublicationUpsert(null, null, "10.1000/xyz", "Smith A", "New Title", "Nature")));

            assertThat(result.action()).isEqualTo(MergeAction.UPDATED);
            assertThat(existing.getPublications()).hasSize(1);
            assertThat(stored.getAuthors()).isEqualTo("Smith A");
            assertThat(stored.getTitle()).isEqualTo("New Title");
            assertThat(stored.getJournal()).isEqualTo("Nature");
        }

        @Test
        void doi_match_withIdenticalValues_isUnchanged() {
            var stored = storedPublication((short) 1, null, "10.1000/xyz", "Doe J", "A Study", "Nature");
            var existing = entryWithPublication(stored);

            var result = policy.merge(existing, upsertWithPublication(
                    new ProteinPublicationUpsert((short) 1, null, "10.1000/xyz", "Doe J", "A Study", "Nature")));

            assertThat(result.action()).isEqualTo(MergeAction.UNCHANGED);
            assertThat(existing.getPublications()).hasSize(1);
        }

        @Test
        void citationHash_match_whenPubmedIdAndDoiAbsent_mergesIntoExisting() {
            var stored = storedPublication((short) 1, null, null, "Doe J", "A Study", "Nature");
            var existing = entryWithPublication(stored);

            var result = policy.merge(existing, upsertWithPublication(
                    new ProteinPublicationUpsert((short) 2, null, null, "Doe J", "A Study", "Nature")));

            assertThat(result.action()).isEqualTo(MergeAction.UPDATED);
            assertThat(existing.getPublications()).hasSize(1);
            assertThat(stored.getRefNumber()).isEqualTo((short) 2);
        }

        @Test
        void citationHash_match_withIdenticalValues_isUnchanged() {
            var stored = storedPublication((short) 1, null, null, "Doe J", "A Study", "Nature");
            var existing = entryWithPublication(stored);

            var result = policy.merge(existing, upsertWithPublication(
                    new ProteinPublicationUpsert((short) 1, null, null, "Doe J", "A Study", "Nature")));

            assertThat(result.action()).isEqualTo(MergeAction.UNCHANGED);
            assertThat(existing.getPublications()).hasSize(1);
        }

        @Test
        void citationHash_mismatch_onAnyField_insertsNewPublication() {
            // Each citation component participates in the hash: changing any one
            // of authors/title/journal must not match the stored row.
            var stored = storedPublication((short) 1, null, null, "Doe J", "A Study", "Nature");
            var existing = entryWithPublication(stored);

            var result = policy.merge(existing, upsertWithPublication(
                    new ProteinPublicationUpsert((short) 2, null, null, "Doe J", "A Study", "Science")));

            assertThat(result.action()).isEqualTo(MergeAction.UPDATED);
            assertThat(existing.getPublications()).hasSize(2);
            assertThat(stored.getJournal()).isEqualTo("Nature");
        }

        @Test
        void pubmedId_present_butUnmatched_insertsNewPublication() {
            // A present pubmedId short-circuits the chain: even an identical
            // citation triple must not match a stored row keyed by a different pubmedId.
            var stored = storedPublication((short) 1, "99999", null, "Doe J", "A Study", "Nature");
            var existing = entryWithPublication(stored);

            var result = policy.merge(existing, upsertWithPublication(
                    new ProteinPublicationUpsert((short) 2, "12345", null, "Doe J", "A Study", "Nature")));

            assertThat(result.action()).isEqualTo(MergeAction.UPDATED);
            assertThat(existing.getPublications()).hasSize(2);
            assertThat(stored.getPubmedId()).isEqualTo("99999");
        }

        @Test
        void doi_present_butUnmatched_insertsNewPublication() {
            // A present doi short-circuits the citation hash: an identical
            // citation triple must not match a stored row keyed by a different doi.
            var stored = storedPublication((short) 1, null, "10.1000/old", "Doe J", "A Study", "Nature");
            var existing = entryWithPublication(stored);

            var result = policy.merge(existing, upsertWithPublication(
                    new ProteinPublicationUpsert((short) 2, null, "10.1000/new", "Doe J", "A Study", "Nature")));

            assertThat(result.action()).isEqualTo(MergeAction.UPDATED);
            assertThat(existing.getPublications()).hasSize(2);
            assertThat(stored.getDoi()).isEqualTo("10.1000/old");
        }

        @Test
        void allIdentifiersAbsent_withNullCitationFields_matchesByNullHash() {
            // Degenerate case: both sides hash (null, null, null) and therefore
            // match; only the present refNumber changes the stored row.
            var stored = storedPublication((short) 1, null, null, null, null, null);
            var existing = entryWithPublication(stored);

            var result = policy.merge(existing, upsertWithPublication(
                    new ProteinPublicationUpsert((short) 2, null, null, null, null, null)));

            assertThat(result.action()).isEqualTo(MergeAction.UPDATED);
            assertThat(existing.getPublications()).hasSize(1);
            assertThat(stored.getRefNumber()).isEqualTo((short) 2);
        }
    }

    // ── Conflicting child values (§4.12) ─────────────────────────────────────
    //
    // Same natural key, different scalar values: the incoming (last writer) wins
    // on present fields, absent fields keep the stored value, and no duplicate
    // child row is inserted.

    @Nested
    class ConflictingChildValues {

        @Test
        void duplicateGoIdWithinPayload_mergesPresentFieldsAndReplayIsUnchanged() {
            var incoming = ProteinEntryUpsert.builder()
                    .accession("P12345")
                    .goTerms(new LinkedHashSet<>(List.of(
                            new GoTermUpsert("GO:0008150", 'P', "initial", null),
                            new GoTermUpsert("GO:0008150", null, "corrected", null))))
                    .build();

            var result = policy.merge(null, incoming);
            assertThat(result.action()).isEqualTo(MergeAction.CREATED);
            assertThat(result.newGoTerms()).singleElement().satisfies(term -> {
                assertThat(term.getAspect()).isEqualTo('P');
                assertThat(term.getDescription()).isEqualTo("corrected");
            });
            assertThat(result.mergedEntry().getGoTerms()).containsExactlyElementsOf(result.newGoTerms());
            assertThat(policy.merge(result.mergedEntry(), incoming).action()).isEqualTo(MergeAction.UNCHANGED);
        }

        @Test
        void duplicateOwnedChildKeysWithinPayload_areMergedWithoutChangingReplay() {
            var incoming = ProteinEntryUpsert.builder()
                    .accession("P12345")
                    .features(new LinkedHashSet<>(List.of(
                            new ProteinFeatureUpsert("CHAIN", 1, 100, null, "F1", null),
                            new ProteinFeatureUpsert("CHAIN", 1, 100, null, null, "E1"))))
                    .crossReferences(new LinkedHashSet<>(List.of(
                            new CrossReferenceUpsert("PDB", "1ABC", "A", null),
                            new CrossReferenceUpsert("PDB", "1ABC", null, "X-ray"))))
                    .hostOrganisms(new LinkedHashSet<>(List.of(
                            new HostOrganismUpsert(10090, "Mus musculus"),
                            new HostOrganismUpsert(10090, "House mouse"))))
                    .publications(new LinkedHashSet<>(List.of(
                            new ProteinPublicationUpsert(null, "12345", null, "Doe J", "Original title", null),
                            new ProteinPublicationUpsert(null, "12345", null, null, "Updated title", "Nature"))))
                    .build();
            var existing = existingEntry((short) 5);

            assertThat(policy.merge(existing, incoming).action()).isEqualTo(MergeAction.UPDATED);
            assertThat(existing.getFeatures()).singleElement().satisfies(feature -> {
                assertThat(feature.getFeatureId()).isEqualTo("F1");
                assertThat(feature.getEvidence()).isEqualTo("E1");
            });
            assertThat(existing.getCrossReferences()).singleElement().satisfies(xref -> {
                assertThat(xref.getSecondaryId()).isEqualTo("A");
                assertThat(xref.getTertiaryInfo()).isEqualTo("X-ray");
            });
            assertThat(existing.getHostOrganisms()).extracting(HostOrganism::getName).containsExactly("House mouse");
            assertThat(existing.getPublications()).singleElement().satisfies(publication -> {
                assertThat(publication.getAuthors()).isEqualTo("Doe J");
                assertThat(publication.getTitle()).isEqualTo("Updated title");
                assertThat(publication.getJournal()).isEqualTo("Nature");
            });
            assertThat(policy.merge(existing, incoming).action()).isEqualTo(MergeAction.UNCHANGED);
        }

        @Test
        void goTerm_sameGoId_differentAspectAndDescription_lastWriterWins() {
            var existing = existingEntry((short) 5);
            var stored = new GoTerm();
            stored.setId(1);
            stored.setGoId("GO:0008150");
            stored.setAspect('B');
            stored.setDescription("old description");
            existing.getGoTerms().add(stored);

            var result = policy.merge(existing, ProteinEntryUpsert.builder()
                    .accession("P12345")
                    .goTerms(Set.of(new GoTermUpsert("GO:0008150", 'F', "new description", null)))
                    .build());

            assertThat(result.action()).isEqualTo(MergeAction.UPDATED);
            assertThat(existing.getGoTerms()).hasSize(1);
            assertThat(stored.getAspect()).isEqualTo('F');
            assertThat(stored.getDescription()).isEqualTo("new description");
            assertThat(result.newGoTerms()).isEmpty();
        }

        @Test
        void feature_sameNaturalKey_differentFeatureIdAndEvidence_lastWriterWins() {
            var existing = existingEntry((short) 5);
            var stored = new ProteinFeature();
            stored.setId(1L);
            stored.setFeatureType("CHAIN");
            stored.setStartPos(1);
            stored.setEndPos(100);
            stored.setNote("main chain");
            stored.setFeatureId("F1");
            stored.setEvidence("E1");
            existing.getFeatures().add(stored);

            var result = policy.merge(existing, ProteinEntryUpsert.builder()
                    .accession("P12345")
                    .features(Set.of(new ProteinFeatureUpsert("CHAIN", 1, 100, "main chain", "F2", "E2")))
                    .build());

            assertThat(result.action()).isEqualTo(MergeAction.UPDATED);
            assertThat(existing.getFeatures()).hasSize(1);
            assertThat(stored.getNote()).isEqualTo("main chain");
            assertThat(stored.getFeatureId()).isEqualTo("F2");
            assertThat(stored.getEvidence()).isEqualTo("E2");
        }

        @Test
        void crossReference_sameNaturalKey_differentSecondaryId_lastWriterWins_nullKeepsStored() {
            var existing = existingEntry((short) 5);
            var stored = new CrossReference();
            stored.setId(1L);
            stored.setSource("PDB");
            stored.setIdentifier("1ABC");
            stored.setSecondaryId("old-secondary");
            stored.setTertiaryInfo("old-tertiary");
            existing.getCrossReferences().add(stored);

            var result = policy.merge(existing, ProteinEntryUpsert.builder()
                    .accession("P12345")
                    .crossReferences(Set.of(new CrossReferenceUpsert("PDB", "1ABC", "new-secondary", null)))
                    .build());

            assertThat(result.action()).isEqualTo(MergeAction.UPDATED);
            assertThat(existing.getCrossReferences()).hasSize(1);
            assertThat(stored.getSecondaryId()).isEqualTo("new-secondary");
            assertThat(stored.getTertiaryInfo()).isEqualTo("old-tertiary");
        }

        @Test
        void hostOrganism_sameTaxid_differentName_lastWriterWins() {
            var existing = existingEntry((short) 5);
            var stored = new HostOrganism();
            stored.setId(1);
            stored.setTaxid(10090);
            stored.setName("Mus musculus");
            existing.getHostOrganisms().add(stored);

            var result = policy.merge(existing, ProteinEntryUpsert.builder()
                    .accession("P12345")
                    .hostOrganisms(Set.of(new HostOrganismUpsert(10090, "House mouse")))
                    .build());

            assertThat(result.action()).isEqualTo(MergeAction.UPDATED);
            assertThat(existing.getHostOrganisms()).hasSize(1);
            assertThat(stored.getName()).isEqualTo("House mouse");
        }

        @Test
        void comment_sameType_differentText_insertsSecondComment() {
            // Text is part of the natural key, so a different text is a different
            // child — it must be inserted, not merged into the stored row.
            var existing = existingEntry((short) 5);
            var stored = new ProteinComment();
            stored.setId(1L);
            stored.setCommentType("FUNCTION");
            stored.setText("Does something");
            existing.getComments().add(stored);

            var result = policy.merge(existing, ProteinEntryUpsert.builder()
                    .accession("P12345")
                    .comments(Set.of(new ProteinCommentUpsert("FUNCTION", "Does other things")))
                    .build());

            assertThat(result.action()).isEqualTo(MergeAction.UPDATED);
            assertThat(existing.getComments()).hasSize(2);
            assertThat(stored.getText()).isEqualTo("Does something");
        }

        @Test
        void duplicateKeywordWithinSinglePayload_isInsertedOnce() {
            var existing = existingEntry((short) 5);

            var result = policy.merge(existing, ProteinEntryUpsert.builder()
                    .accession("P12345")
                    .keywords(List.of("Enzyme", "Enzyme"))
                    .build());

            assertThat(result.action()).isEqualTo(MergeAction.UPDATED);
            assertThat(existing.getKeywords()).hasSize(1);
            assertThat(result.newKeywords()).hasSize(1);
        }
    }

    // ── Idempotent re-apply with children (§4.12) ────────────────────────────

    @Nested
    class IdempotentReapplyWithChildren {

        private ProteinEntry fullyPopulatedEntry() {
            var existing = existingEntry((short) 10);

            var keyword = new Keyword();
            keyword.setId(1);
            keyword.setName("Enzyme");
            existing.getKeywords().add(keyword);

            var goTerm = new GoTerm();
            goTerm.setId(1);
            goTerm.setGoId("GO:0008150");
            goTerm.setAspect('B');
            goTerm.setDescription("biological process");
            existing.getGoTerms().add(goTerm);

            var feature = new ProteinFeature();
            feature.setId(1L);
            feature.setFeatureType("CHAIN");
            feature.setStartPos(1);
            feature.setEndPos(100);
            feature.setNote("main chain");
            feature.setFeatureId("F1");
            feature.setEvidence("E1");
            existing.getFeatures().add(feature);

            var xref = new CrossReference();
            xref.setId(1L);
            xref.setSource("PDB");
            xref.setIdentifier("1ABC");
            xref.setSecondaryId("1ABC-A");
            xref.setTertiaryInfo("X-ray");
            existing.getCrossReferences().add(xref);

            var host = new HostOrganism();
            host.setId(1);
            host.setTaxid(10090);
            host.setName("Mus musculus");
            existing.getHostOrganisms().add(host);

            var comment = new ProteinComment();
            comment.setId(1L);
            comment.setCommentType("FUNCTION");
            comment.setText("Does something");
            existing.getComments().add(comment);

            var publication = new ProteinPublication();
            publication.setId(1L);
            publication.setRefNumber((short) 1);
            publication.setPubmedId("12345");
            publication.setDoi("10.1000/xyz");
            publication.setAuthors("Doe J");
            publication.setTitle("A Study");
            publication.setJournal("Nature");
            existing.getPublications().add(publication);

            return existing;
        }

        private ProteinEntryUpsert identicalPayload() {
            return ProteinEntryUpsert.builder()
                    .accession("P12345")
                    .entryName("EXISTING")
                    .entryVersion((short) 10)
                    .organismName("Homo sapiens")
                    .taxid(9606)
                    .length(500)
                    .evidenceLevel((short) 3)
                    .reviewed(true)
                    .keywords(List.of("Enzyme"))
                    .goTerms(Set.of(new GoTermUpsert("GO:0008150", 'B', "biological process", null)))
                    .features(Set.of(new ProteinFeatureUpsert("CHAIN", 1, 100, "main chain", "F1", "E1")))
                    .crossReferences(Set.of(new CrossReferenceUpsert("PDB", "1ABC", "1ABC-A", "X-ray")))
                    .hostOrganisms(Set.of(new HostOrganismUpsert(10090, "Mus musculus")))
                    .comments(Set.of(new ProteinCommentUpsert("FUNCTION", "Does something")))
                    .publications(Set.of(new ProteinPublicationUpsert(
                            (short) 1, "12345", "10.1000/xyz", "Doe J", "A Study", "Nature")))
                    .build();
        }

        @Test
        void identicalPayloadWithAllChildren_returnsUnchangedAndDuplicatesNothing() {
            var existing = fullyPopulatedEntry();

            var result = policy.merge(existing, identicalPayload());

            assertThat(result.action()).isEqualTo(MergeAction.UNCHANGED);
            assertThat(result.newKeywords()).isEmpty();
            assertThat(result.newGoTerms()).isEmpty();
            assertThat(existing.getKeywords()).hasSize(1);
            assertThat(existing.getGoTerms()).hasSize(1);
            assertThat(existing.getFeatures()).hasSize(1);
            assertThat(existing.getCrossReferences()).hasSize(1);
            assertThat(existing.getHostOrganisms()).hasSize(1);
            assertThat(existing.getComments()).hasSize(1);
            assertThat(existing.getPublications()).hasSize(1);
        }
    }

    // ── Feature natural key: null note vs literal "null" (§4.12) ─────────────

    @Nested
    class FeatureKeyNullNote {

        private ProteinFeature storedFeature(String note) {
            var feature = new ProteinFeature();
            feature.setId(1L);
            feature.setFeatureType("CHAIN");
            feature.setStartPos(1);
            feature.setEndPos(100);
            feature.setNote(note);
            feature.setFeatureId("F1");
            feature.setEvidence("E1");
            return feature;
        }

        @Test
        void nullNote_doesNotCollideWithLiteralNullNote() {
            // String-concatenated keys rendered both as "CHAIN|1|100|null".
            var existing = existingEntry((short) 5);
            var stored = storedFeature(null);
            existing.getFeatures().add(stored);

            var result = policy.merge(existing, ProteinEntryUpsert.builder()
                    .accession("P12345")
                    .features(Set.of(new ProteinFeatureUpsert("CHAIN", 1, 100, "null", "F2", "E2")))
                    .build());

            assertThat(result.action()).isEqualTo(MergeAction.UPDATED);
            assertThat(existing.getFeatures()).hasSize(2);
            assertThat(stored.getNote()).isNull();
            assertThat(stored.getFeatureId()).isEqualTo("F1");
        }

        @Test
        void literalNullNote_doesNotCollideWithNullNote() {
            var existing = existingEntry((short) 5);
            var stored = storedFeature("null");
            existing.getFeatures().add(stored);

            var result = policy.merge(existing, ProteinEntryUpsert.builder()
                    .accession("P12345")
                    .features(Set.of(new ProteinFeatureUpsert("CHAIN", 1, 100, null, "F2", "E2")))
                    .build());

            assertThat(result.action()).isEqualTo(MergeAction.UPDATED);
            assertThat(existing.getFeatures()).hasSize(2);
            assertThat(stored.getNote()).isEqualTo("null");
            assertThat(stored.getFeatureId()).isEqualTo("F1");
        }

        @Test
        void delimiterInsideComponent_doesNotCollide() {
            // Old concatenation produced "CHAIN|1|100|200|n" for both rows.
            var existing = existingEntry((short) 5);
            var stored = new ProteinFeature();
            stored.setId(1L);
            stored.setFeatureType("CHAIN|1");
            stored.setStartPos(100);
            stored.setEndPos(200);
            stored.setNote("n");
            stored.setFeatureId("F1");
            existing.getFeatures().add(stored);

            var result = policy.merge(existing, ProteinEntryUpsert.builder()
                    .accession("P12345")
                    .features(Set.of(new ProteinFeatureUpsert("CHAIN", 1, 100, "200|n", "F2", null)))
                    .build());

            assertThat(result.action()).isEqualTo(MergeAction.UPDATED);
            assertThat(existing.getFeatures()).hasSize(2);
            assertThat(stored.getFeatureId()).isEqualTo("F1");
        }
    }

    // ── Comment natural key: hashCode collision (§4.12) ──────────────────────

    @Nested
    class CommentKeyHashCollision {

        @Test
        void hashCollidingTexts_areDistinctComments() {
            // Precondition: the classic String.hashCode() collision the old
            // commentKey() relied on. Record keys must not conflate them.
            assertThat("FB".hashCode()).isEqualTo("Ea".hashCode());

            var existing = existingEntry((short) 5);
            var stored = new ProteinComment();
            stored.setId(1L);
            stored.setCommentType("FUNCTION");
            stored.setText("FB");
            existing.getComments().add(stored);

            var result = policy.merge(existing, ProteinEntryUpsert.builder()
                    .accession("P12345")
                    .comments(Set.of(new ProteinCommentUpsert("FUNCTION", "Ea")))
                    .build());

            assertThat(result.action()).isEqualTo(MergeAction.UPDATED);
            assertThat(existing.getComments()).hasSize(2);
            assertThat(stored.getText()).isEqualTo("FB");
        }

        @Test
        void identicalText_reapply_isUnchanged() {
            var existing = existingEntry((short) 5);
            var stored = new ProteinComment();
            stored.setId(1L);
            stored.setCommentType("FUNCTION");
            stored.setText("FB");
            existing.getComments().add(stored);

            var result = policy.merge(existing, ProteinEntryUpsert.builder()
                    .accession("P12345")
                    .comments(Set.of(new ProteinCommentUpsert("FUNCTION", "FB")))
                    .build());

            assertThat(result.action()).isEqualTo(MergeAction.UNCHANGED);
            assertThat(existing.getComments()).hasSize(1);
        }
    }
}
