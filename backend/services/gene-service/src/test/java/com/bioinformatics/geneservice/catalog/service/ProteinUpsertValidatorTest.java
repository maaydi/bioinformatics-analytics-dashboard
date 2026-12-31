package com.bioinformatics.geneservice.catalog.service;

import com.bioinformatics.gene.model.v1.*;
import com.bioinformatics.gene.model.v1.ProteinEntryUpsert.ProteinEntryUpsertBuilder;
import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.arguments;

class ProteinUpsertValidatorTest {

    private static final String NUL = String.valueOf((char) 0);

    private final ProteinUpsertValidator validator =
            new ProteinUpsertValidator(Validation.buildDefaultValidatorFactory().getValidator());

    private static ProteinEntryUpsertBuilder protein() {
        return ProteinEntryUpsert.builder().accession("P10001").entryName("NAME").organismName("Homo sapiens")
                .taxid(9606).length(100).evidenceLevel((short) 1);
    }

    static Stream<Arguments> unstorableItems() {
        return Stream.of(
                arguments(protein().accession(" "), "Accession is required"),
                arguments(protein().entryName(" "), "Entry name must not be blank"),
                arguments(protein().organismName(""), "Organism name must not be blank"),
                arguments(protein().evidenceLevel((short) 0), "Evidence level must be between 1 and 5"),
                arguments(protein().evidenceLevel((short) 6), "Evidence level must be between 1 and 5"),
                arguments(protein().sequence("M" + NUL), "Text must not contain a NUL character"),
                arguments(protein().lineage(new String[]{"a" + NUL}), "Text must not contain a NUL character"),
                arguments(protein().keywords(List.of("a" + NUL)), "Text must not contain a NUL character"),
                arguments(protein().comments(Set.of(new ProteinCommentUpsert("FUNCTION", "a" + NUL))),
                        "Text must not contain a NUL character"),
                arguments(protein().geneNameSynonyms(new String[]{"a", null}), "Lists of names must not contain null"),
                arguments(protein().metadataJsonb(""), "Metadata must be valid JSON"),
                arguments(protein().metadataJsonb("{} {}"), "Metadata must be valid JSON"),
                arguments(protein().metadataJsonb("{\"a\": [\"\\u0000\"]}"), "Metadata must be valid JSON"),
                arguments(protein().keywords(Arrays.asList("a", null)), "Keyword name is required"),
                arguments(protein().goTerms(Set.of(new GoTermUpsert(null, 'P', "d", null))), "GO id is required"),
                arguments(protein().goTerms(Set.of(new GoTermUpsert("GO:1", 'X', "d", null))), "GO aspect must be P, F, or C"),
                arguments(protein().goTerms(Set.of(new GoTermUpsert("GO:1", 'P', "d", "12345678901"))),
                        "GO evidence code must have 1 to 10 characters"),
                arguments(protein().goTerms(Set.of(new GoTermUpsert("GO:1", 'P', "d", " "))),
                        "GO evidence code must have 1 to 10 characters"),
                arguments(protein().features(Set.of(new ProteinFeatureUpsert(null, 1, 2, null, null, null))),
                        "Feature type is required"),
                arguments(protein().crossReferences(Set.of(new CrossReferenceUpsert("PDB", null, null, null))),
                        "Cross-reference source and identifier are required"),
                arguments(protein().hostOrganisms(Set.of(new HostOrganismUpsert(1, null))),
                        "Host organism taxid and name are required"),
                arguments(protein().comments(Set.of(new ProteinCommentUpsert(null, "text"))),
                        "Comment type and text are required"),
                arguments(protein().publications(Collections.singleton(null)), "Publication must not be null"));
    }

    @ParameterizedTest
    @MethodSource("unstorableItems")
    void givesTheReasonForAnItemThatCannotBeStored(ProteinEntryUpsertBuilder item, String reason) {
        assertThat(validator.rejectionReason(item.build())).isEqualTo(reason);
    }

    @Test
    void rejectsItemsThatBreakTheContract() {
        assertThat(validator.rejectionReason(protein().accession("NOT-AN-ACCESSION").build()))
                .isEqualTo("accession: Invalid accession format");
        assertThat(validator.rejectionReason(protein()
                .features(Set.of(new ProteinFeatureUpsert("CHAIN", 0, 2, null, null, null))).build()))
                .startsWith("features[].startPos: ");
    }

    @Test
    void acceptsAnItemWithOnlyAnAccession_butNotAsANewEntry() {
        var item = ProteinEntryUpsert.builder().accession("P10001").build();

        assertThat(validator.rejectionReason(item)).isNull();
        assertThat(validator.missingForNewEntry(item)).isEqualTo("Entry name is required");
        assertThat(validator.missingForNewEntry(protein().taxid(null).build())).isEqualTo("Taxid is required");
        assertThat(validator.missingForNewEntry(protein().build())).isNull();
    }

    @Test
    void acceptsValidMetadata() {
        assertThat(validator.rejectionReason(protein().metadataJsonb("{\"a\": [1, null, \"b\"]}").build())).isNull();
    }

    @Test
    void findsGoTermsThatNeedAStoredRow() {
        var item = protein().goTerms(Set.of(
                new GoTermUpsert("GO:1", 'P', "complete", null),
                new GoTermUpsert("GO:2", null, "no aspect", null),
                new GoTermUpsert("GO:3", 'F', null, null),
                new GoTermUpsert("GO:4", 'C', null, null),
                new GoTermUpsert("GO:4", null, "complete together", null))).build();

        assertThat(validator.incompleteGoIds(item)).containsExactlyInAnyOrder("GO:2", "GO:3");
        assertThat(validator.incompleteGoIds(protein().build())).isEmpty();
    }
}
