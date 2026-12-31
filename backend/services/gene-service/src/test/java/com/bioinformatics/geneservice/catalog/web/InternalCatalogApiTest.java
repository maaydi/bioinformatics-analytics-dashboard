package com.bioinformatics.geneservice.catalog.web;

import com.bioinformatics.common.config.security.ServiceTokenMinter;
import com.bioinformatics.common.exception.ErrorResponse;
import com.bioinformatics.gene.model.v1.GoTermDto;
import com.bioinformatics.gene.model.v1.IngestionChunkResult;
import com.bioinformatics.gene.model.v1.IngestionChunkResult.RejectedItem;
import com.bioinformatics.gene.model.v1.IngestionCompletion;
import com.bioinformatics.gene.model.v1.PageResponse;
import com.bioinformatics.gene.model.v1.ProteinDetailDto;
import com.bioinformatics.gene.model.v1.ProteinSummaryDto;
import com.bioinformatics.gene.model.v1.statistics.ProteinStatisticsResult;
import com.bioinformatics.geneservice.catalog.repository.ProteinIngestionRepository;
import com.bioinformatics.geneservice.providers.uniprotkb.service.UniProtApiClient;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.cache.CacheManager;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.client.RestTestClient;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.bioinformatics.shared.models.security.Constants.API_DATA_PROVIDER;
import static com.bioinformatics.shared.models.security.Constants.DATA_PROVIDER_HEADER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * Tests the internal catalog endpoints of ARCH-002 tasks 4.6, 4.9 and 4.10 over HTTP: scopes, chunk ingestion, completion,
 * limits, local reads and the error envelope.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "catalog.internal-api.max-chunk-size=3",
        "catalog.internal-api.max-request-size=10KB"})
@AutoConfigureRestTestClient
class InternalCatalogApiTest {

    private static final String JWT_SECRET = "test-secret-key-at-least-32-characters-long";
    private static final String ISSUER = "bioinformatics-auth";
    private static final String READ = "catalog:read";
    private static final String WRITE = "catalog:write";
    private static final String ENTRY = "/internal/v1/protein-entries/{accession}";
    private static final String SEARCH = "/internal/v1/protein-entries/search";
    private static final String STATISTICS = "/internal/v1/protein-entries/statistics";
    private static final String CHUNK = "/internal/v1/protein-ingestions/{ingestionId}/entries?sourceType={sourceType}";
    private static final String COMPLETION = "/internal/v1/protein-ingestions/{ingestionId}/completion";

    @Autowired
    RestTestClient restClient;
    @Autowired
    ProteinIngestionRepository ingestions;
    @Autowired
    JdbcTemplate jdbcTemplate;
    @Autowired
    CacheManager caches;
    @LocalServerPort
    int port;
    @MockitoBean
    UniProtApiClient uniProtApiClient;

    @TestConfiguration
    static class CacheConfig {
        /** A real cache, to show that internal reads do not use it. */
        @Bean
        @Primary
        CacheManager testCacheManager() {
            return new ConcurrentMapCacheManager();
        }
    }

    // ── access (AC-8) ─────────────────────────────────────────────────────────

    @Test
    void ac8_entryReadNeedsAServiceToken() {
        assertError(restClient.get().uri(ENTRY, "P12345").exchange(), HttpStatus.UNAUTHORIZED, "Invalid credentials")
                .expectHeader().valueMatches(HttpHeaders.WWW_AUTHENTICATE, "Bearer.*");
        assertError(restClient.get().uri(ENTRY, "P12345").header(HttpHeaders.AUTHORIZATION, userToken()).exchange(),
                HttpStatus.FORBIDDEN, "Access Denied");
    }

    @Test
    void eachEndpointNeedsItsOwnScope() {
        assertError(get(WRITE, "P12345"), HttpStatus.FORBIDDEN, "Access Denied");
        assertError(post(WRITE, SEARCH, Map.of()), HttpStatus.FORBIDDEN, "Access Denied");
        assertError(post(WRITE, STATISTICS, statisticsRequest(Map.of())), HttpStatus.FORBIDDEN, "Access Denied");
        assertError(postChunk(READ, "ing-api-scope", "FILE_DAT", List.of(protein("Q30001"))),
                HttpStatus.FORBIDDEN, "Access Denied");
        assertThat(ingestions.existsById("ing-api-scope")).isFalse();
        assertError(complete(READ, "ing-api-scope"), HttpStatus.FORBIDDEN, "Access Denied");
    }

    // ── chunk ingestion ───────────────────────────────────────────────────────

    @Test
    void chunkIsMergedForTheActingUserAndCanBeReadBack() {
        var detailed = protein("Q30011");
        detailed.put("goTerms", List.of(Map.of("goId", "GO:9600001", "aspect", "P", "description", "Term",
                "evidenceCode", "IEA")));
        detailed.put("unknownField", "ignored");

        var result = okChunk("ing-api-1", detailed);

        assertThat(result.created()).isEqualTo(1);
        assertThat(result.rejectedItems()).isEmpty();
        var ledger = ingestions.findById("ing-api-1").orElseThrow();
        assertThat(ledger.getSourceService()).isEqualTo("import-service");
        assertThat(ledger.getSourceType()).isEqualTo("FILE_DAT");
        assertThat(ledger.getInitiatedBy()).isEqualTo("admin-1");
        assertThat(actorOf("Q30011")).isEqualTo("admin-1 USER import-service");

        var entry = get(READ, "Q30011").expectStatus().isOk()
                .expectBody(ProteinDetailDto.class).returnResult().getResponseBody();
        assertThat(entry).isNotNull();
        assertThat(entry.entryName()).isEqualTo("Q30011_HUMAN");
        assertThat(entry.goTerms()).extracting(GoTermDto::goId, GoTermDto::evidenceCode)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("GO:9600001", "IEA"));
    }

    @Test
    void serviceWithoutActingUserIsItsOwnActor() {
        restClient.post().uri(CHUNK, "ing-api-2", "UNIPROT_API")
                .header(HttpHeaders.AUTHORIZATION, serviceToken(WRITE, null))
                .contentType(MediaType.APPLICATION_JSON).body(List.of(protein("Q30021"))).exchange()
                .expectStatus().isOk();

        assertThat(ingestions.findById("ing-api-2").orElseThrow().getInitiatedBy()).isNull();
        assertThat(actorOf("Q30021")).isEqualTo("import-service SERVICE import-service");
    }

    @Test
    void invalidEntriesAreRejectedOneByOne() {
        var badFeature = protein("Q30032");
        badFeature.put("features", List.of(Map.of("featureType", "x".repeat(31))));

        var result = okChunk("ing-api-3", protein("NOT-AN-ACCESSION"), protein("Q30031"), badFeature);

        assertThat(result.created()).isEqualTo(1);
        assertThat(result.rejected()).isEqualTo(2);
        assertThat(result.rejectedItems()).extracting(RejectedItem::itemIndex).containsExactly(0, 2);
        assertThat(result.rejectedItems().getFirst().reason()).isEqualTo("accession: Invalid accession format");
        assertThat(result.rejectedItems().getLast().reason()).startsWith("features[].featureType: ");
        get(READ, "Q30031").expectStatus().isOk();
        get(READ, "Q30032").expectStatus().isNotFound();
    }

    @Test
    void nullEntryIsARejectedItem() {
        var result = postChunk(WRITE, "ing-api-4", "FILE_DAT", Collections.singletonList(null)).expectStatus().isOk()
                .expectBody(IngestionChunkResult.class).returnResult().getResponseBody();

        assertThat(result).isNotNull();
        assertThat(result.rejectedItems()).containsExactly(new RejectedItem(0, null, "Entry is null"));
    }

    // ── completion ────────────────────────────────────────────────────────────

    @Test
    void completionEndsTheIngestionWithOneEvent() {
        okChunk("ing-api-11", protein("Q30091"), protein("NOT-AN-ACCESSION"));
        okChunk("ing-api-11", protein("Q30091"), protein("Q30092"));

        var completion = okCompletion("ing-api-11");

        assertThat(completion.completedAt()).isNotNull();
        assertThat(completion).isEqualTo(new IngestionCompletion("ing-api-11", "FILE_DAT", 2, 0, 1, 0, 1,
                completion.completedAt()));
        var ledger = ingestions.findById("ing-api-11").orElseThrow();
        assertThat(ledger.getStatus()).isEqualTo("COMPLETED");
        assertThat(ledger.getCompletedAt()).isEqualTo(completion.completedAt());

        assertThat(okCompletion("ing-api-11")).as("repeated call").isEqualTo(completion);

        // Fails when there is more than one row
        var event = jdbcTemplate.queryForMap("""
                SELECT aggregate_type, aggregate_version, event_type, topic, message_key, published_at,
                       correlation_id = payload->>'correlationId' AS same_correlation_id,
                       payload->>'eventType' AS envelope_type, payload->>'occurredAt' AS occurred_at,
                       jsonb_exists(payload, 'aggregateVersion') AS has_version,
                       payload->'actor'->>'identity' AS actor, payload->'payload'->>'ingestionId' AS ingestion_id,
                       payload->'payload'->>'sourceType' AS source_type, payload->'payload'->>'created' AS created,
                       payload->'payload'->>'unchanged' AS unchanged, payload->'payload'->>'rejected' AS rejected,
                       payload->'payload'->>'completedAt' AS completed_at
                FROM catalog_outbox WHERE aggregate_id = 'ing-api-11'""");
        assertThat(event).containsEntry("aggregate_type", "PROTEIN_INGESTION")
                .containsEntry("aggregate_version", null)
                .containsEntry("event_type", "INGESTION_COMPLETED")
                .containsEntry("topic", "catalog.protein-ingestion.completed.v1")
                .containsEntry("message_key", "ing-api-11")
                .containsEntry("published_at", null)
                .containsEntry("same_correlation_id", true)
                .containsEntry("envelope_type", "INGESTION_COMPLETED")
                .containsEntry("occurred_at", completion.completedAt().toString())
                .containsEntry("has_version", false)
                .containsEntry("actor", "admin-1")
                .containsEntry("ingestion_id", "ing-api-11")
                .containsEntry("source_type", "FILE_DAT")
                .containsEntry("created", "2")
                .containsEntry("unchanged", "1")
                .containsEntry("rejected", "1")
                .containsEntry("completed_at", completion.completedAt().toString());
    }

    @Test
    void everyCompletionCallClearsTheLocalCatalogCachesOnly() {
        okChunk("ing-api-12", protein("Q30101"));

        for (var call : List.of("first", "repeated")) {
            var names = List.of("geneList", "geneSearch", "geneDetail", "geneList-kb", "savedFilters");
            names.forEach(name -> caches.getCache(name).put("key", "old"));

            okCompletion("ing-api-12");

            assertThat(names).as(call).filteredOn(name -> caches.getCache(name).get("key") != null)
                    .containsExactly("geneList-kb", "savedFilters");
        }
    }

    @Test
    void completedIngestionTakesNoMoreChunks() {
        okChunk("ing-api-13", protein("Q30111"));
        var completion = okCompletion("ing-api-13");

        assertError(postChunk(WRITE, "ing-api-13", "FILE_DAT", List.of(protein("Q30112"))), HttpStatus.CONFLICT,
                "Ingestion is already completed: ing-api-13");

        get(READ, "Q30112").expectStatus().isNotFound();
        assertThat(okCompletion("ing-api-13")).isEqualTo(completion);
    }

    @Test
    void completionOfAnUnknownIngestionIsNotFound() {
        assertError(complete(WRITE, "ing-api-unknown"), HttpStatus.NOT_FOUND, "Ingestion not found: ing-api-unknown");
        complete(WRITE, "x".repeat(101)).expectStatus().isBadRequest();
    }

    // ── request errors ────────────────────────────────────────────────────────

    @Test
    void invalidChunkRequestsAreRefusedWithTheErrorEnvelope() {
        var chunk = List.of(protein("Q30041"));

        assertError(postChunk(WRITE, "ing-api-5", "CSV", chunk), HttpStatus.BAD_REQUEST,
                "sourceType: must be FILE_DAT, FILE_TSV, or UNIPROT_API");
        assertError(post(WRITE, "/internal/v1/protein-ingestions/ing-api-5/entries", chunk), HttpStatus.BAD_REQUEST,
                "Required parameter 'sourceType' is missing");
        assertError(postChunk(WRITE, "ing-api-5", "FILE_DAT", List.of()), HttpStatus.BAD_REQUEST,
                "entries: must not be empty");
        assertError(postChunk(WRITE, "ing-api-5", "FILE_DAT", "[{"), HttpStatus.BAD_REQUEST,
                "Request body is missing or malformed");
        postChunk(WRITE, "x".repeat(101), "FILE_DAT", chunk).expectStatus().isBadRequest();
        assertThat(ingestions.existsById("ing-api-5")).isFalse();
    }

    @Test
    void chunkWithTooManyEntriesIsRefused() {
        var entries = List.of(protein("Q30051"), protein("Q30052"), protein("Q30053"), protein("Q30054"));

        assertError(postChunk(WRITE, "ing-api-6", "FILE_DAT", entries), HttpStatus.CONTENT_TOO_LARGE,
                "Chunk has 4 entries, the maximum is 3");
        assertThat(ingestions.existsById("ing-api-6")).isFalse();
    }

    @Test
    void bodyWithAKnownLengthOverTheLimitIsRefused() {
        assertError(postChunk(WRITE, "ing-api-7", "FILE_DAT", oversizedBody()), HttpStatus.CONTENT_TOO_LARGE,
                "Request body exceeds the maximum of 10240 bytes");
    }

    @Test
    void chunkedBodyOverTheLimitIsRefused() throws Exception {
        var body = oversizedBody().getBytes(StandardCharsets.UTF_8);
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port
                        + "/internal/v1/protein-ingestions/ing-api-8/entries?sourceType=FILE_DAT"))
                .version(HttpClient.Version.HTTP_1_1)
                .header(HttpHeaders.AUTHORIZATION, serviceToken(WRITE, "admin-1"))
                .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .POST(HttpRequest.BodyPublishers.ofInputStream(() -> new ByteArrayInputStream(body)))
                .build();
        try (var client = HttpClient.newHttpClient()) {
            var response = client.send(request, HttpResponse.BodyHandlers.ofString());

            assertThat(response.statusCode()).isEqualTo(413);
            assertThat(response.body()).contains("Request body exceeds the maximum of 10240 bytes");
        }
    }

    // ── reads ─────────────────────────────────────────────────────────────────

    @Test
    void unknownEntryIsNotFound() {
        assertError(get(READ, "Q39999"), HttpStatus.NOT_FOUND, "Protein not found with accession: Q39999");
    }

    @Test
    void readsShowEveryChunkAtOnce() {
        okChunk("ing-api-9", protein("Q30061"));
        get(READ, "Q30061").expectStatus().isOk();
        assertThat(search(Map.of("accession", "Q30061")).content()).extracting(ProteinSummaryDto::entryName)
                .containsExactly("Q30061_HUMAN");

        var renamed = protein("Q30061");
        renamed.put("entryName", "RENAMED");
        okChunk("ing-api-9", renamed);

        assertThat(search(Map.of("accession", "Q30061")).content()).extracting(ProteinSummaryDto::entryName)
                .containsExactly("RENAMED");
        get(READ, "Q30061").expectStatus().isOk().expectBody().jsonPath("$.entryName").isEqualTo("RENAMED");
    }

    @Test
    void searchIsPagedAndAlwaysLocal() {
        okChunk("ing-api-10", organism("Q30071"), organism("Q30072"), organism("Q30073"));

        var page = search(Map.of("organism", "Internal search organism", "page", 1, "size", 2, "sort", "accession"));
        assertThat(page.content()).extracting(ProteinSummaryDto::accession).containsExactly("Q30073");
        assertThat(page.totalElements()).isEqualTo(3);
        assertThat(page.totalPages()).isEqualTo(2);

        var defaults = search(Map.of("organism", "Internal search organism"));
        assertThat(defaults.content()).hasSize(3);
        assertThat(defaults.page()).isZero();
        assertThat(defaults.size()).isEqualTo(50);
        verifyNoInteractions(uniProtApiClient);
    }

    @ParameterizedTest
    @CsvSource({"size, 201, 400", "goTermId, GO:1, 400", "sort, unknown, 422"})
    void invalidSearchIsRefused(String field, String value, int status) {
        post(READ, SEARCH, Map.of(field, value)).expectStatus().isEqualTo(status)
                .expectBody().jsonPath("$.status").isEqualTo(status);
    }

    // ── statistics ────────────────────────────────────────────────────────────

    @Test
    void statisticsAreLocalAndShowEveryChunkAtOnce() {
        var criteria = Map.<String, Object>of("organism", "Internal statistics organism");
        okChunk("ing-api-14", statisticsOrganism("Q30121"));

        var first = statistics(criteria);
        assertThat(first.kpis().totalProteins()).isEqualTo(1);
        assertThat(first.generatedAt()).isNotNull();
        assertThat(first.criteria().organism()).isEqualTo("Internal statistics organism");

        okChunk("ing-api-14", statisticsOrganism("Q30122"));

        var second = statistics(criteria);
        assertThat(second.kpis().totalProteins()).isEqualTo(2);
        assertThat(second.organisms()).extracting(ProteinStatisticsResult.OrganismCount::total).containsExactly(2);
        assertThat(second.generatedAt()).isAfter(first.generatedAt());
        verifyNoInteractions(uniProtApiClient);
    }

    /** The default messages depend on the locale, so only the field is checked. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "{\"organismLimit\": 1, \"keywordLimit\": 1}                                | criteria: ",
            "{\"criteria\": {}, \"organismLimit\": 0, \"keywordLimit\": 1}               | organismLimit: ",
            "{\"criteria\": {}, \"organismLimit\": 1, \"keywordLimit\": 501}             | keywordLimit: ",
            "{\"criteria\": {\"size\": 201}, \"organismLimit\": 1, \"keywordLimit\": 1} | criteria.size: "})
    void invalidStatisticsRequestIsRefused(String body, String field) {
        post(READ, STATISTICS, body).expectStatus().isBadRequest()
                .expectBody().jsonPath("$.message").value(String.class, value -> assertThat(value).startsWith(field));
    }

    // ── helpers ───────────────────────────────────────────────────────────────

    private static Map<String, Object> protein(String accession) {
        return new HashMap<>(Map.of("accession", accession, "entryName", accession + "_HUMAN",
                "organismName", "Homo sapiens", "taxid", 9606, "length", 100, "evidenceLevel", 1));
    }

    private static Map<String, Object> organism(String accession) {
        var protein = protein(accession);
        protein.put("organismName", "Internal search organism");
        return protein;
    }

    private static Map<String, Object> statisticsOrganism(String accession) {
        var protein = protein(accession);
        protein.put("organismName", "Internal statistics organism");
        return protein;
    }

    private static Map<String, Object> statisticsRequest(Map<String, Object> criteria) {
        return Map.of("criteria", criteria, "organismLimit", 50, "keywordLimit", 100);
    }

    private static String oversizedBody() {
        return "[{\"accession\": \"Q30081\", \"sequence\": \"" + "M".repeat(20_000) + "\"}]";
    }

    @SafeVarargs
    private IngestionChunkResult okChunk(String ingestionId, Map<String, Object>... entries) {
        var result = postChunk(WRITE, ingestionId, "FILE_DAT", List.of(entries)).expectStatus().isOk()
                .expectBody(IngestionChunkResult.class).returnResult().getResponseBody();
        assertThat(result).isNotNull();
        return result;
    }

    private RestTestClient.ResponseSpec postChunk(String scope, String ingestionId, String sourceType, Object body) {
        return restClient.post().uri(CHUNK, ingestionId, sourceType)
                .header(HttpHeaders.AUTHORIZATION, serviceToken(scope, "admin-1"))
                .contentType(MediaType.APPLICATION_JSON).body(body).exchange();
    }

    private RestTestClient.ResponseSpec complete(String scope, String ingestionId) {
        return restClient.post().uri(COMPLETION, ingestionId)
                .header(HttpHeaders.AUTHORIZATION, serviceToken(scope, "admin-1")).exchange();
    }

    private IngestionCompletion okCompletion(String ingestionId) {
        var completion = complete(WRITE, ingestionId).expectStatus().isOk()
                .expectBody(IngestionCompletion.class).returnResult().getResponseBody();
        assertThat(completion).isNotNull();
        return completion;
    }

    private RestTestClient.ResponseSpec post(String scope, String uri, Object body) {
        return restClient.post().uri(uri)
                .header(HttpHeaders.AUTHORIZATION, serviceToken(scope, "admin-1"))
                .contentType(MediaType.APPLICATION_JSON).body(body).exchange();
    }

    private RestTestClient.ResponseSpec get(String scope, String accession) {
        return restClient.get().uri(ENTRY, accession)
                .header(HttpHeaders.AUTHORIZATION, serviceToken(scope, "admin-1")).exchange();
    }

    /** Asks for the remote provider, which the internal search must ignore. */
    private PageResponse<ProteinSummaryDto> search(Map<String, Object> criteria) {
        var page = restClient.post().uri(SEARCH)
                .header(HttpHeaders.AUTHORIZATION, serviceToken(READ, null))
                .header(DATA_PROVIDER_HEADER, API_DATA_PROVIDER)
                .contentType(MediaType.APPLICATION_JSON).body(criteria).exchange()
                .expectStatus().isOk()
                .expectBody(new ParameterizedTypeReference<PageResponse<ProteinSummaryDto>>() {
                }).returnResult().getResponseBody();
        assertThat(page).isNotNull();
        return page;
    }

    /** Asks for the remote provider, which the statistics must ignore. */
    private ProteinStatisticsResult statistics(Map<String, Object> criteria) {
        var result = restClient.post().uri(STATISTICS)
                .header(HttpHeaders.AUTHORIZATION, serviceToken(READ, null))
                .header(DATA_PROVIDER_HEADER, API_DATA_PROVIDER)
                .contentType(MediaType.APPLICATION_JSON).body(statisticsRequest(criteria)).exchange()
                .expectStatus().isOk()
                .expectBody(ProteinStatisticsResult.class).returnResult().getResponseBody();
        assertThat(result).isNotNull();
        return result;
    }

    private static RestTestClient.ResponseSpec assertError(RestTestClient.ResponseSpec response, HttpStatus status,
                                                           String message) {
        response.expectStatus().isEqualTo(status.value());
        var error = response.expectBody(ErrorResponse.class).returnResult().getResponseBody();
        assertThat(error).isNotNull();
        assertThat(error.status()).isEqualTo(status.value());
        assertThat(error.error()).isEqualTo(status.getReasonPhrase());
        assertThat(error.message()).isEqualTo(message);
        assertThat(error.timestamp()).isNotNull();
        return response;
    }

    private String actorOf(String accession) {
        return jdbcTemplate.queryForObject("""
                SELECT concat_ws(' ', payload->'actor'->>'identity', payload->'actor'->>'type',
                                 payload->'actor'->>'sourceService')
                FROM catalog_outbox WHERE aggregate_id = ?""", String.class, accession);
    }

    private static String serviceToken(String scope, String actingUser) {
        return "Bearer " + new ServiceTokenMinter(JWT_SECRET, ISSUER, 300)
                .mint("import-service", "gene-service", scope, actingUser);
    }

    private static String userToken() {
        var now = Instant.now();
        var jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), new JWTClaimsSet.Builder()
                .subject("user-1").audience("bioinformatics-dashboard-clients").issuer(ISSUER)
                .issueTime(Date.from(now)).expirationTime(Date.from(now.plusSeconds(300)))
                .claim("type", "access").claim("roles", List.of("ADMIN")).build());
        try {
            jwt.sign(new MACSigner(JWT_SECRET.getBytes(StandardCharsets.UTF_8)));
        } catch (JOSEException e) {
            throw new IllegalStateException("Failed to sign test token", e);
        }
        return "Bearer " + jwt.serialize();
    }
}
