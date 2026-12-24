package com.bioinformatics.exportservice.controller;

import com.bioinformatics.common.exception.ErrorResponse;
import com.bioinformatics.exportservice.batch.ExportJobExecutor;
import com.bioinformatics.exportservice.dto.*;
import com.bioinformatics.exportservice.entity.ExportPipeline;
import com.bioinformatics.exportservice.repository.ExportPipelineRepository;
import com.bioinformatics.gene.model.v1.GeneSearchRequest;
import com.bioinformatics.gene.model.v1.PageResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.client.RestTestClient;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;

import static com.bioinformatics.shared.models.security.AppClaims.ROLES;
import static com.bioinformatics.shared.models.security.AppClaims.TYPE;
import static com.bioinformatics.shared.models.security.Constants.*;
import static com.bioinformatics.shared.models.security.TypeClaimValue.ACCESS_TOKEN;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class ExportPipelineControllerIntegrationTest {

    private static final String JWT_SECRET = "test-signing-secret-for-jwt-32bytes";
    private static final String JWT_ISSUER = "bioinformatics-auth";
    private static final String JWT_AUDIENCE = "bioinformatics-dashboard-clients";

    @Autowired
    private RestTestClient restClient;

    @Autowired
    private ExportPipelineRepository exportPipelineRepository;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private ExportJobExecutor exportJobExecutor;

    @BeforeEach
    void setUp() {
        exportPipelineRepository.deleteAll();
    }

    @Test
    void createPipeline_withValidRequest_returnsCreated() {
        var request = new ExportPipelineCreateRequest(
                "protein-export",
                "Export accession and names",
                GeneSearchRequest.builder()
                        .accession("P12345")
                        .reviewed(true)
                        .page(0)
                        .size(10)
                        .direction("asc")
                        .sort("accession")
                        .build(),
                DefaultExportFormat.CSV,
                List.of("accession", "entryName", "geneNamePrimary")
        );

        restClient.post()
                .uri("/api/v1/exports/pipelines")
                .contentType(MediaType.APPLICATION_JSON)
                .header(HttpHeaders.AUTHORIZATION, BEARER + adminJwt())
                .header(DATA_PROVIDER_HEADER, POSTGRES_DATA_PROVIDER)
                .body(request)
                .exchange()
                .expectStatus().isCreated()
                .expectBody(ExportPipelineResponse.class)
                .consumeWith(result -> {
                    var body = result.getResponseBody();
                    assertThat(body).isNotNull();
                    assertThat(body.name()).isEqualTo("protein-export");
                    assertThat(body.status()).isEqualTo(ExportStatus.QUEUED);
                    assertThat(body.format()).isEqualTo(DefaultExportFormat.CSV);
                    assertThat(body.fieldSchema()).containsExactly("accession", "entryName", "geneNamePrimary");
                });

        assertThat(exportPipelineRepository.count()).isEqualTo(1);
    }

    @Test
    void listPipelines_returnsPagedSummaries() {
        exportPipelineRepository.save(buildPipeline("export-one", ExportStatus.COMPLETED));
        exportPipelineRepository.save(buildPipeline("export-two", ExportStatus.RUNNING));

        restClient.get()
                .uri("/api/v1/exports/pipelines?page=0&size=10")
                .header(HttpHeaders.AUTHORIZATION, BEARER + adminJwt())
                .exchange()
                .expectStatus().isOk()
                .expectBody(new ParameterizedTypeReference<PageResponse<ExportPipelineResponse>>() {
                })
                .consumeWith(result -> {
                    var body = result.getResponseBody();
                    assertThat(body).isNotNull();
                    assertThat(body.content()).hasSize(2);
                    assertThat(body.totalElements()).isEqualTo(2);
                    assertThat(body.totalPages()).isEqualTo(1);
                    assertThat(body.page()).isEqualTo(0);
                });
    }

    @Test
    void getPipeline_withValidId_returnsPipeline() {
        var saved = exportPipelineRepository.save(buildPipeline("detail-export", ExportStatus.QUEUED));

        restClient.get()
                .uri("/api/v1/exports/pipelines/{id}", saved.getId())
                .header(HttpHeaders.AUTHORIZATION, BEARER + adminJwt())
                .exchange()
                .expectStatus().isOk()
                .expectBody(ExportPipelineResponse.class)
                .consumeWith(result -> {
                    var body = result.getResponseBody();
                    assertThat(body).isNotNull();
                    assertThat(body.id()).isEqualTo(saved.getId());
                    assertThat(body.name()).isEqualTo("detail-export");
                    assertThat(body.status()).isEqualTo(ExportStatus.QUEUED);
                    assertThat(body.filter().accession()).isEqualTo("P12345");
                });
    }

    @Test
    void getPipelineStatus_withValidId_returnsProgress() {
        var saved = exportPipelineRepository.save(buildPipeline("status-export", ExportStatus.RUNNING));

        restClient.get()
                .uri("/api/v1/exports/pipelines/{id}/status", saved.getId())
                .header(HttpHeaders.AUTHORIZATION, BEARER + adminJwt())
                .exchange()
                .expectStatus().isOk()
                .expectBody(ExportJobStatusResponse.class)
                .consumeWith(result -> {
                    var body = result.getResponseBody();
                    assertThat(body).isNotNull();
                    assertThat(body.pipelineId()).isEqualTo(saved.getId());
                    assertThat(body.status()).isEqualTo(ExportStatus.RUNNING);
                    assertThat(body.progressPercent()).isZero();
                    assertThat(body.updatedAt()).isNotNull();
                });
    }

    @ParameterizedTest
    @CsvSource({"QUEUED,download", "RUNNING,download", "FAILED,download", "RUNNING,download-file", "FAILED,download-file"})
    void download_ofAnExportThatIsNotCompleted_returnsConflict(ExportStatus status, String endpoint) {
        var saved = exportPipelineRepository.save(buildPipeline("unfinished-export", status));

        restClient.get()
                .uri("/api/v1/exports/pipelines/{id}/{endpoint}", saved.getId(), endpoint)
                .header(HttpHeaders.AUTHORIZATION, BEARER + adminJwt())
                .exchange()
                .expectStatus().isEqualTo(HttpStatus.CONFLICT)
                .expectBody(ErrorResponse.class)
                .consumeWith(result -> {
                    var body = result.getResponseBody();
                    assertThat(body).isNotNull();
                    assertThat(body.status()).isEqualTo(409);
                    assertThat(body.message()).contains("unfinished-export");
                });
    }

    @Test
    void getAvailableFields_returnsFieldSchemas() {
        restClient.get()
                .uri("/api/v1/exports/fields")
                .header(HttpHeaders.AUTHORIZATION, BEARER + adminJwt())
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .consumeWith(result -> {
                    var body = result.getResponseBody();
                    assertThat(body).isNotNull();
                    assertThat(body).isNotEmpty();
                    assertThat(new String(body, StandardCharsets.UTF_8)).contains("fieldName");
                });
    }

    @Test
    void listPipelines_withoutAuthentication_returnsUnauthorized() {
        restClient.get()
                .uri("/api/v1/exports/pipelines?page=0&size=10")
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void createPipeline_withoutAllowedRole_returnsForbidden() {
        var request = new ExportPipelineCreateRequest(
                "blocked-export",
                "blocked",
                GeneSearchRequest.builder().accession("P12345").build(),
                DefaultExportFormat.CSV,
                List.of("accession")
        );

        restClient.post()
                .uri("/api/v1/exports/pipelines")
                .contentType(MediaType.APPLICATION_JSON)
                .header(HttpHeaders.AUTHORIZATION, BEARER + guestJwt())
                .body(request)
                .exchange()
                .expectStatus().isForbidden();
    }

    private ExportPipeline buildPipeline(String name, ExportStatus status) {
        return ExportPipeline.builder()
                .userId("admin_user")
                .name(name)
                .description("Generated by test")
                .filterJson(GeneSearchRequest.builder()
                        .accession("P12345")
                        .reviewed(true)
                        .page(0)
                        .size(10)
                        .direction("asc")
                        .sort("accession")
                        .build())
                .format(DefaultExportFormat.CSV)
                .fieldSchema(objectMapper.valueToTree(List.of("accession", "entryName", "geneNamePrimary")))
                .status(status)
                .createdAt(Instant.now())
                .build();
    }

    private static String adminJwt() {
        return jwt("admin_user", List.of(ADMIN_ROLE));
    }

    private static String guestJwt() {
        return jwt("guest_user", List.of("GUEST"));
    }

    private static String jwt(String subject, List<String> roles) {
        return Jwts.builder().issuer(JWT_ISSUER).subject(subject)
                .audience().add(JWT_AUDIENCE).and()
                .issuedAt(new Date()).expiration(Date.from(Instant.now().plusSeconds(300)))
                .claim(TYPE.getClaim(), ACCESS_TOKEN.getValue())
                .claim(ROLES.getClaim(), roles)
                .signWith(Keys.hmacShaKeyFor(JWT_SECRET.getBytes(StandardCharsets.UTF_8)))
                .compact();
    }
}
