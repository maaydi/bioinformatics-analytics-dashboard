package com.bioinformatics.geneservice.catalog.service;

import com.bioinformatics.gene.model.v1.GoTermUpsert;
import com.bioinformatics.gene.model.v1.ProteinEntryUpsert;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Validator;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.lang.reflect.RecordComponent;
import java.util.*;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;

/**
 * Finds the items of an ingestion chunk that the catalog tables would refuse (ARCH-002 task 4.5) or that break the
 * Bean Validation rules of {@link ProteinEntryUpsert} (task 4.6).
 *
 * <p>A chunk is one transaction, and PostgreSQL aborts it at the first refused row. Such an item must therefore be
 * rejected before anything is written, or the valid items of the chunk are lost with it. The rules follow the
 * {@code NOT NULL} and {@code CHECK} constraints of the gene-service migrations. A reason never repeats the value.
 */
@Component
@RequiredArgsConstructor
public final class ProteinUpsertValidator {

    private static final ObjectMapper JSON =
            new ObjectMapper().enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    private final Validator beanValidator;

    /**
     * @return why the item can never be stored, or {@code null} if it can
     */
    public String rejectionReason(ProteinEntryUpsert incoming) {
        if (incoming == null) {
            return "Entry is null";
        }
        if (isMissing(incoming.accession())) {
            return "Accession is required";
        }
        if (isBlank(incoming.entryName())) {
            return "Entry name must not be blank";
        }
        if (isBlank(incoming.organismName())) {
            return "Organism name must not be blank";
        }
        if (incoming.evidenceLevel() != null && (incoming.evidenceLevel() < 1 || incoming.evidenceLevel() > 5)) {
            return "Evidence level must be between 1 and 5";
        }
        if (containsNul(incoming)) {
            return "Text must not contain a NUL character";
        }
        if (hasNullElement(incoming.geneNameSynonyms()) || hasNullElement(incoming.geneOrfNames())
                || hasNullElement(incoming.geneOrderedLocus()) || hasNullElement(incoming.lineage())) {
            return "Lists of names must not contain null";
        }
        if (incoming.metadataJsonb() != null && !isStorableJson(incoming.metadataJsonb())) {
            return "Metadata must be valid JSON";
        }
        var childReason = childRejectionReason(incoming);
        return childReason != null ? childReason : contractViolation(incoming);
    }

    private String contractViolation(ProteinEntryUpsert incoming) {
        return beanValidator.validate(incoming).stream()
                .map(violation -> violation.getPropertyPath() + ": " + violation.getMessage())
                .min(Comparator.naturalOrder())
                .orElse(null);
    }

    /**
     * Checks the values that only a new protein needs. For a stored protein, an absent value keeps the stored one
     * (§3.2).
     *
     * @return the first missing value, or {@code null} if the protein can be created
     */
    public String missingForNewEntry(ProteinEntryUpsert incoming) {
        if (incoming.entryName() == null) {
            return "Entry name is required";
        }
        if (incoming.organismName() == null) {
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

    /**
     * Returns the GO ids that a valid item gives without an aspect or a description. Such a term can only be linked
     * if the catalog already has it.
     */
    public Set<String> incompleteGoIds(ProteinEntryUpsert incoming) {
        if (incoming.goTerms() == null) {
            return Set.of();
        }
        return incoming.goTerms().stream()
                .collect(Collectors.groupingBy(GoTermUpsert::goId))
                .entrySet().stream()
                .filter(term -> term.getValue().stream().allMatch(up -> up.aspect() == null)
                        || term.getValue().stream().allMatch(up -> up.description() == null))
                .map(Map.Entry::getKey)
                .collect(Collectors.toSet());
    }

    private static String childRejectionReason(ProteinEntryUpsert incoming) {
        if (anyInvalid(incoming.keywords(), ProteinUpsertValidator::isMissing)) {
            return "Keyword name is required";
        }
        if (anyInvalid(incoming.goTerms(), term -> isMissing(term.goId()))) {
            return "GO id is required";
        }
        if (anyInvalid(incoming.goTerms(), term -> term.aspect() != null && "PFC".indexOf(term.aspect()) < 0)) {
            return "GO aspect must be P, F, or C";
        }
        if (anyInvalid(incoming.goTerms(), term -> term.evidenceCode() != null
                && (term.evidenceCode().isBlank() || term.evidenceCode().length() > 10))) {
            return "GO evidence code must have 1 to 10 characters";
        }
        if (anyInvalid(incoming.features(), feature -> isMissing(feature.featureType()))) {
            return "Feature type is required";
        }
        if (anyInvalid(incoming.crossReferences(),
                reference -> isMissing(reference.source()) || isMissing(reference.identifier()))) {
            return "Cross-reference source and identifier are required";
        }
        if (anyInvalid(incoming.hostOrganisms(), host -> host.taxid() == null || isMissing(host.name()))) {
            return "Host organism taxid and name are required";
        }
        if (anyInvalid(incoming.comments(),
                comment -> isMissing(comment.commentType()) || isMissing(comment.text()))) {
            return "Comment type and text are required";
        }
        if (anyInvalid(incoming.publications(), _ -> false)) {
            return "Publication must not be null";
        }
        return null;
    }

    private static <T> boolean anyInvalid(Collection<T> children, Predicate<T> invalid) {
        return children != null && children.stream().anyMatch(child -> child == null || invalid.test(child));
    }

    private static boolean isBlank(String value) {
        return value != null && value.isBlank();
    }

    private static boolean isMissing(String value) {
        return value == null || value.isBlank();
    }

    private static boolean hasNullElement(String[] values) {
        return values != null && Arrays.stream(values).anyMatch(Objects::isNull);
    }

    /**
     * PostgreSQL text cannot hold a NUL character. Reads every field of the record, so that a new one is covered too.
     */
    private static boolean containsNul(Object value) {
        return switch (value) {
            case null -> false;
            case String text -> text.indexOf(0) >= 0;
            case Object[] values -> Arrays.stream(values).anyMatch(ProteinUpsertValidator::containsNul);
            case Collection<?> values -> values.stream().anyMatch(ProteinUpsertValidator::containsNul);
            case Record values -> Arrays.stream(values.getClass().getRecordComponents())
                    .anyMatch(component -> containsNul(read(values, component)));
            default -> false;
        };
    }

    private static Object read(Record values, RecordComponent component) {
        try {
            return component.getAccessor().invoke(values);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Cannot read " + component.getName(), e);
        }
    }

    private static boolean isStorableJson(String text) {
        try {
            var json = JSON.readTree(text);
            return !json.isMissingNode() && !jsonContainsNul(json);
        } catch (JsonProcessingException e) {
            return false;
        }
    }

    /**
     * {@code JSONB} also refuses an escaped NUL character, in a value or in a property name.
     */
    private static boolean jsonContainsNul(JsonNode json) {
        if (json.isTextual()) {
            return json.textValue().indexOf(0) >= 0;
        }
        return json.properties().stream().anyMatch(property -> property.getKey().indexOf(0) >= 0)
                || StreamSupport.stream(json.spliterator(), false).anyMatch(ProteinUpsertValidator::jsonContainsNul);
    }
}
