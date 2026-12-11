package com.bioinformatics.gene.model.v1;

import com.bioinformatics.gene.model.v1.event.CatalogActor;
import com.bioinformatics.gene.model.v1.event.CatalogEvent;
import com.bioinformatics.gene.model.v1.event.ProteinEntryChangedPayload;
import com.bioinformatics.gene.model.v1.event.ProteinIngestionCompletedPayload;
import com.bioinformatics.gene.model.v1.statistics.ProteinStatisticsRequest;
import com.bioinformatics.gene.model.v1.statistics.ProteinStatisticsResult;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GeneModelLibContractTest {

    private final ObjectMapper objectMapper = JsonMapper.builder()
            .addModule(new JavaTimeModule())
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .build();

    @Test
    void everyRecordIgnoresUnknownFields() {
        Class<?>[] recordTypes = {
                CrossReferenceDto.class,
                CrossReferenceUpsert.class,
                GeneSearchRequest.class,
                GoTermDto.class,
                GoTermUpsert.class,
                HostOrganismDto.class,
                HostOrganismUpsert.class,
                IngestionChunkResult.class,
                IngestionChunkResult.RejectedItem.class,
                IngestionCompletion.class,
                KeywordDto.class,
                PageResponse.class,
                ProteinCommentDto.class,
                ProteinCommentUpsert.class,
                ProteinDetailDto.class,
                ProteinEntryUpsert.class,
                ProteinFeatureDto.class,
                ProteinFeatureUpsert.class,
                ProteinPublicationDto.class,
                ProteinPublicationUpsert.class,
                ProteinSummaryDto.class,
                SavedFilter.class,
                CatalogActor.class,
                CatalogEvent.class,
                ProteinEntryChangedPayload.class,
                ProteinIngestionCompletedPayload.class,
                ProteinStatisticsRequest.class,
                ProteinStatisticsResult.class,
                ProteinStatisticsResult.AnalyticsSubset.class,
                ProteinStatisticsResult.DashboardKpis.class,
                ProteinStatisticsResult.EvidenceDistribution.class,
                ProteinStatisticsResult.KeywordFrequency.class,
                ProteinStatisticsResult.LengthHistogramBucket.class,
                ProteinStatisticsResult.LengthWeightCount.class,
                ProteinStatisticsResult.OrganismCount.class,
                ProteinStatisticsResult.ReviewedRatio.class
        };

        for (Class<?> recordType : recordTypes) {
            assertTrue(recordType.isRecord(), recordType.getName() + " must remain a record");
            assertDoesNotThrow(
                    () -> objectMapper.readValue("{\"futureField\":true}", recordType),
                    recordType.getName() + " must ignore unknown fields"
            );
        }
    }

    @Test
    void movedContractsMatchTheirAdditiveJsonSnapshots() throws Exception {
        var request = GeneSearchRequest.builder()
                .globalSearch("kinase")
                .accession("P12345")
                .entryName("KIN1_TEST")
                .geneNamePrimary("KIN1")
                .proteinFullName("kinase")
                .reviewed(true)
                .organism("Test organism")
                .taxid(9606)
                .lineage("Eukaryota")
                .lengthMin(10)
                .lengthMax(100)
                .molecularWeightMin(100)
                .molecularWeightMax(1000)
                .evidenceLevels(List.of(1, 2))
                .keywords(List.of("kinase"))
                .goTermId("GO:0004672")
                .goAspect("F")
                .featureType("DOMAIN")
                .crossRefSource("PDB")
                .page(1)
                .size(25)
                .sort("accession")
                .direction("asc")
                .build();

        assertMatchesAdditiveSnapshot(objectMapper.valueToTree(request), """
                {
                  "globalSearch": "kinase",
                  "accession": "P12345",
                  "entryName": "KIN1_TEST",
                  "geneNamePrimary": "KIN1",
                  "proteinFullName": "kinase",
                  "reviewed": true,
                  "organism": "Test organism",
                  "taxid": 9606,
                  "lineage": "Eukaryota",
                  "lengthMin": 10,
                  "lengthMax": 100,
                  "molecularWeightMin": 100,
                  "molecularWeightMax": 1000,
                  "evidenceLevels": [1, 2],
                  "keywords": ["kinase"],
                  "goTermId": "GO:0004672",
                  "goAspect": "F",
                  "featureType": "DOMAIN",
                  "crossRefSource": "PDB",
                  "page": 1,
                  "size": 25,
                  "sort": "accession",
                  "direction": "asc"
                }
                """);
        assertMatchesAdditiveSnapshot(
                objectMapper.valueToTree(new PageResponse<>(List.of("entry"), 1, 25, 30, 2)),
                """
                        {"content":["entry"],"page":1,"size":25,"totalElements":30,"totalPages":2}
                        """
        );
        assertMatchesAdditiveSnapshot(
                objectMapper.valueToTree(new SavedFilter(7L, "reviewed", request, Instant.parse("2026-01-02T03:04:05Z"))),
                """
                        {
                          "id": 7,
                          "name": "reviewed",
                          "createdAt": "2026-01-02T03:04:05Z",
                          "filterJson": {
                            "globalSearch": "kinase",
                            "accession": "P12345",
                            "page": 1,
                            "size": 25,
                            "direction": "asc"
                          }
                        }
                        """
        );
    }

    @Test
    void upsertAndEventJsonKeepStableContractFields() {
        var upsert = ProteinEntryUpsert.builder().accession("P12345").build();
        JsonNode upsertJson = objectMapper.valueToTree(upsert);
        assertContainsProperties(upsertJson, Set.of(
                "accession", "entryName", "reviewed", "integratedDate", "sequenceDate", "updatedDate",
                "sequenceVersion", "entryVersion", "proteinFullName", "proteinShortName", "proteinEcNumber",
                "geneNamePrimary", "geneNameSynonyms", "geneOrfNames", "geneOrderedLocus", "organismName",
                "organismCommonName", "taxid", "lineage", "length", "molecularWeight", "sequenceChecksum",
                "sequence", "evidenceLevel", "metadataJsonb", "keywords", "features", "goTerms",
                "crossReferences", "hostOrganisms", "comments", "publications"
        ));
        assertFalse(upsertJson.has("id"), "upserts must not expose a server-owned identifier");
        List.of(
                new CrossReferenceUpsert("PDB", "1ABC", null, null),
                new GoTermUpsert("GO:0004672", 'F', null),
                new HostOrganismUpsert(9606, "Homo sapiens"),
                new ProteinFeatureUpsert("DOMAIN", 1, 10, null, null, null),
                new ProteinCommentUpsert("FUNCTION", "kinase activity"),
                new ProteinPublicationUpsert(null, "12345", null, null, null, null)
        ).forEach(child -> assertFalse(
                objectMapper.valueToTree(child).has("id"),
                child.getClass().getSimpleName() + " must not expose a server-owned identifier"
        ));

        var event = new CatalogEvent<>(
                UUID.fromString("123e4567-e89b-12d3-a456-426614174000"),
                "INGESTION_COMPLETED",
                1,
                Instant.parse("2026-01-02T03:04:05Z"),
                null,
                "correlation-1",
                new CatalogActor("import-service", "SERVICE", "import-service"),
                new ProteinIngestionCompletedPayload(
                        "ingestion-1", "FILE_DAT", 1, 0, 0, 0, 0, Instant.parse("2026-01-02T03:04:05Z")
                )
        );
        JsonNode eventJson = objectMapper.valueToTree(event);
        assertContainsProperties(eventJson, Set.of(
                "eventId", "eventType", "schemaVersion", "occurredAt", "correlationId", "actor", "payload"
        ));
        assertFalse(eventJson.has("aggregateVersion"), "completion events omit aggregateVersion");
    }

    private void assertMatchesAdditiveSnapshot(JsonNode actual, String baselineJson) throws Exception {
        assertSnapshotSubset(objectMapper.readTree(baselineJson), actual, "$");
    }

    private static void assertSnapshotSubset(JsonNode expected, JsonNode actual, String path) {
        assertTrue(actual != null, path + " is missing");
        if (expected.isObject()) {
            expected.fields().forEachRemaining(field ->
                    assertSnapshotSubset(field.getValue(), actual.get(field.getKey()), path + "." + field.getKey()));
        } else if (expected.isNumber() && actual.isNumber()) {
            assertTrue(expected.decimalValue().compareTo(actual.decimalValue()) == 0,
                    () -> "Expected " + path + " to be " + expected + " but was " + actual);
        } else {
            assertTrue(expected.equals(actual),
                    () -> "Expected " + path + " to be " + expected + " but was " + actual);
        }
    }

    private static void assertContainsProperties(JsonNode actual, Set<String> expected) {
        Set<String> actualProperties = new java.util.HashSet<>();
        actual.fieldNames().forEachRemaining(actualProperties::add);
        assertTrue(actualProperties.containsAll(expected),
                () -> "Expected properties " + expected + " but was " + actualProperties);
    }
}
