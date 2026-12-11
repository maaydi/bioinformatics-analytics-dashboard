package com.bioinformatics.common.models;

import com.bioinformatics.gene.model.v1.CrossReferenceDto;
import com.bioinformatics.gene.model.v1.CrossReferenceUpsert;
import com.bioinformatics.gene.model.v1.GeneSearchRequest;
import com.bioinformatics.gene.model.v1.GoTermDto;
import com.bioinformatics.gene.model.v1.GoTermUpsert;
import com.bioinformatics.gene.model.v1.HostOrganismDto;
import com.bioinformatics.gene.model.v1.HostOrganismUpsert;
import com.bioinformatics.gene.model.v1.IngestionChunkResult;
import com.bioinformatics.gene.model.v1.IngestionCompletion;
import com.bioinformatics.gene.model.v1.KeywordDto;
import com.bioinformatics.gene.model.v1.PageResponse;
import com.bioinformatics.gene.model.v1.ProteinCommentDto;
import com.bioinformatics.gene.model.v1.ProteinCommentUpsert;
import com.bioinformatics.gene.model.v1.ProteinDetailDto;
import com.bioinformatics.gene.model.v1.ProteinEntryUpsert;
import com.bioinformatics.gene.model.v1.ProteinFeatureDto;
import com.bioinformatics.gene.model.v1.ProteinFeatureUpsert;
import com.bioinformatics.gene.model.v1.ProteinPublicationDto;
import com.bioinformatics.gene.model.v1.ProteinPublicationUpsert;
import com.bioinformatics.gene.model.v1.ProteinSummaryDto;
import com.bioinformatics.gene.model.v1.SavedFilter;
import com.bioinformatics.gene.model.v1.event.CatalogActor;
import com.bioinformatics.gene.model.v1.event.CatalogEvent;
import com.bioinformatics.gene.model.v1.event.CatalogTopics;
import com.bioinformatics.gene.model.v1.event.ProteinEntryChangedPayload;
import com.bioinformatics.gene.model.v1.event.ProteinIngestionCompletedPayload;
import com.bioinformatics.gene.model.v1.statistics.ProteinStatisticsRequest;
import com.bioinformatics.gene.model.v1.statistics.ProteinStatisticsResult;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class GeneModelContractSerializationTest {
    private final ObjectMapper objectMapper = new ObjectMapper();

    private static final List<Class<?>> SHARED_RECORD_TYPES = List.of(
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
            ProteinStatisticsResult.DashboardKpis.class,
            ProteinStatisticsResult.LengthHistogramBucket.class,
            ProteinStatisticsResult.OrganismCount.class,
            ProteinStatisticsResult.ReviewedRatio.class,
            ProteinStatisticsResult.EvidenceDistribution.class,
            ProteinStatisticsResult.KeywordFrequency.class,
            ProteinStatisticsResult.LengthWeightCount.class,
            ProteinStatisticsResult.AnalyticsSubset.class
    );

    @Test
    void everySharedRecordIgnoresUnknownFields() throws Exception {
        for (var recordType : SHARED_RECORD_TYPES) {
            assertThat(recordType.isRecord()).as("%s is a record", recordType.getName()).isTrue();
            assertThat(objectMapper.readValue("{\"futureField\":\"ignored\"}", recordType))
                    .as("unknown fields are ignored by %s", recordType.getName())
                    .isNotNull();
        }
    }

    @Test
    void catalogTopicsKeepTheirVersionedNames() {
        assertThat(CatalogTopics.PROTEIN_ENTRY_CHANGED)
                .isEqualTo("catalog.protein-entry.changed.v1");
        assertThat(CatalogTopics.PROTEIN_INGESTION_COMPLETED)
                .isEqualTo("catalog.protein-ingestion.completed.v1");
    }

    @Test
    void reusedSearchAndPageContractsKeepTheirJsonShapes() throws Exception {
        var request = GeneSearchRequest.builder()
                .accession("P12345")
                .page(2)
                .size(25)
                .build();
        var page = new PageResponse<>(List.of("entry"), 2, 25, 30, 2);
        var savedFilter = new SavedFilter(7L, "curated", request, null);

        assertThat(objectMapper.readTree(objectMapper.writeValueAsString(request)))
                .isEqualTo(objectMapper.readTree("""
                        {"accession":"P12345","page":2,"size":25}
                        """));
        assertThat(objectMapper.readTree(objectMapper.writeValueAsString(page)))
                .isEqualTo(objectMapper.readTree("""
                        {"content":["entry"],"page":2,"size":25,"totalElements":30,"totalPages":2}
                        """));
        assertThat(objectMapper.readTree(objectMapper.writeValueAsString(savedFilter)))
                .isEqualTo(objectMapper.readTree("""
                        {"id":7,"name":"curated","filterJson":{"accession":"P12345","page":2,"size":25},"createdAt":null}
                        """));
    }

    @Test
    void upsertUsesWriteFieldsWithoutServerOwnedIdsOrTimestamps() throws Exception {
        var upsert = ProteinEntryUpsert.builder()
                .accession("P12345")
                .features(Set.of(new ProteinFeatureUpsert("DOMAIN", 10, 20, null, null, null)))
                .build();

        var json = objectMapper.readTree(objectMapper.writeValueAsString(upsert));

        assertThat(json.get("accession").asText()).isEqualTo("P12345");
        assertThat(json.get("proteinFullName").isNull()).isTrue();
        assertThat(json.has("id")).isFalse();
        assertThat(json.has("createdAt")).isFalse();
        assertThat(json.get("features").get(0).has("id")).isFalse();
        assertThat(json).isEqualTo(objectMapper.readTree("""
                {
                  "accession": "P12345",
                  "entryName": null,
                  "reviewed": null,
                  "integratedDate": null,
                  "sequenceDate": null,
                  "updatedDate": null,
                  "sequenceVersion": null,
                  "entryVersion": null,
                  "proteinFullName": null,
                  "proteinShortName": null,
                  "proteinEcNumber": null,
                  "geneNamePrimary": null,
                  "geneNameSynonyms": null,
                  "geneOrfNames": null,
                  "geneOrderedLocus": null,
                  "organismName": null,
                  "organismCommonName": null,
                  "taxid": null,
                  "lineage": null,
                  "length": null,
                  "molecularWeight": null,
                  "sequenceChecksum": null,
                  "sequence": null,
                  "evidenceLevel": null,
                  "metadataJsonb": null,
                  "keywords": null,
                  "features": [
                    {
                      "featureType": "DOMAIN",
                      "startPos": 10,
                      "endPos": 20,
                      "note": null,
                      "featureId": null,
                      "evidence": null
                    }
                  ],
                  "goTerms": null,
                  "crossReferences": null,
                  "hostOrganisms": null,
                  "comments": null,
                  "publications": null
                }
                """));
    }

    @Test
    void ingestionContractsKeepTheirJsonShapes() throws Exception {
        var chunk = new IngestionChunkResult(
                1, 2, 3, 4, 5,
                List.of(new IngestionChunkResult.RejectedItem(8, "BAD", "invalid accession")));
        var completion = new IngestionCompletion(
                "ingestion-1", "FILE_DAT", 1, 2, 3, 4, 5, null);

        assertThat(objectMapper.readTree(objectMapper.writeValueAsString(chunk)))
                .isEqualTo(objectMapper.readTree("""
                        {
                          "created": 1,
                          "updated": 2,
                          "unchanged": 3,
                          "stale": 4,
                          "rejected": 5,
                          "rejectedItems": [
                            {"itemIndex": 8, "accession": "BAD", "reason": "invalid accession"}
                          ]
                        }
                        """));
        assertThat(objectMapper.readTree(objectMapper.writeValueAsString(completion)))
                .isEqualTo(objectMapper.readTree("""
                        {
                          "ingestionId": "ingestion-1",
                          "sourceType": "FILE_DAT",
                          "created": 1,
                          "updated": 2,
                          "unchanged": 3,
                          "stale": 4,
                          "rejected": 5,
                          "completedAt": null
                        }
                        """));
    }

    @Test
    void catalogEventAndStatisticsContractsExposeTheirRequiredData() throws Exception {
        var payload = new ProteinEntryChangedPayload(
                "P12345", 2L, "ENTRY", true, "Protein", "GENE", List.of(),
                "Organism", 9606, List.of("Eukaryota"), 100, 1200, (short) 1,
                List.of("Keyword"), List.of("GO:0000001"), List.of("DOMAIN"), List.of("RefSeq"));
        var event = new CatalogEvent<>(
                UUID.fromString("00000000-0000-0000-0000-000000000001"),
                "UPDATED", 1, null, 2L, "correlation",
                new CatalogActor("user", "USER", "import-service"), payload);
        var eventJson = objectMapper.readTree(objectMapper.writeValueAsString(event));

        assertThat(eventJson).isEqualTo(objectMapper.readTree("""
                {
                  "eventId": "00000000-0000-0000-0000-000000000001",
                  "eventType": "UPDATED",
                  "schemaVersion": 1,
                  "occurredAt": null,
                  "aggregateVersion": 2,
                  "correlationId": "correlation",
                  "actor": {
                    "identity": "user",
                    "type": "USER",
                    "sourceService": "import-service"
                  },
                  "payload": {
                    "accession": "P12345",
                    "revision": 2,
                    "entryName": "ENTRY",
                    "reviewed": true,
                    "proteinFullName": "Protein",
                    "geneNamePrimary": "GENE",
                    "geneNameSynonyms": [],
                    "organismName": "Organism",
                    "taxid": 9606,
                    "lineage": ["Eukaryota"],
                    "length": 100,
                    "molecularWeight": 1200,
                    "evidenceLevel": 1,
                    "keywords": ["Keyword"],
                    "goTermIds": ["GO:0000001"],
                    "featureTypes": ["DOMAIN"],
                    "crossReferenceSources": ["RefSeq"]
                  }
                }
                """));

        var statistics = new ProteinStatisticsResult(
                null,
                GeneSearchRequest.builder().build(),
                new ProteinStatisticsResult.DashboardKpis(10, 7, 3, 2, 2, 120, 5000, 10, 300),
                List.of(new ProteinStatisticsResult.LengthHistogramBucket(1, 0, 99, 2)),
                List.of(new ProteinStatisticsResult.OrganismCount("Organism", 9606, 10, 7, 3, 120)),
                List.of(new ProteinStatisticsResult.ReviewedRatio(true, 7)),
                List.of(new ProteinStatisticsResult.EvidenceDistribution(1, "Experimental", 7)),
                List.of(new ProteinStatisticsResult.KeywordFrequency("Keyword", 4)),
                List.of(new ProteinStatisticsResult.LengthWeightCount(100, 1200, 1)),
                new ProteinStatisticsResult.AnalyticsSubset(10, 120, 7, 70, List.of(), List.of()));
        var statisticsJson = objectMapper.readTree(objectMapper.writeValueAsString(statistics));

        assertThat(statisticsJson).isEqualTo(objectMapper.readTree("""
                {
                  "generatedAt": null,
                  "criteria": {},
                  "kpis": {
                    "totalProteins": 10,
                    "reviewedCount": 7,
                    "unreviewedCount": 3,
                    "organismCount": 2,
                    "taxonCount": 2,
                    "avgLength": 120,
                    "avgMolecularWeight": 5000,
                    "minLength": 10,
                    "maxLength": 300
                  },
                  "lengthHistogram": [
                    {"bucket": 1, "rangeMin": 0, "rangeMax": 99, "count": 2}
                  ],
                  "organisms": [
                    {
                      "organismName": "Organism",
                      "taxid": 9606,
                      "total": 10,
                      "reviewedCount": 7,
                      "unreviewedCount": 3,
                      "avgLength": 120
                    }
                  ],
                  "reviewedRatios": [{"reviewed": true, "count": 7}],
                  "evidenceLevels": [
                    {"evidenceLevel": 1, "label": "Experimental", "count": 7}
                  ],
                  "keywordFrequencies": [{"keyword": "Keyword", "count": 4}],
                  "lengthWeightCounts": [
                    {"length": 100, "moleculeWeight": 1200, "count": 1}
                  ],
                  "subset": {
                    "count": 10,
                    "avgLength": 120,
                    "reviewedCount": 7,
                    "reviewedRatio": 70,
                    "lengthDistribution": [],
                    "evidenceDistribution": []
                  }
                }
                """));
    }
}
