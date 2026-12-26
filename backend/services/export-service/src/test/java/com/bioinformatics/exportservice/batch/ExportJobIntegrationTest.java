package com.bioinformatics.exportservice.batch;

import com.bioinformatics.common.gene.entity.GoTerm;
import com.bioinformatics.common.gene.entity.Keyword;
import com.bioinformatics.common.gene.entity.ProteinEntry;
import com.bioinformatics.common.gene.entity.ProteinFeature;
import com.bioinformatics.common.gene.repository.ProteinEntryRepository;
import com.bioinformatics.common.gene.service.ProteinEntryService;
import com.bioinformatics.common.providers.uniprotkb.service.UniProtApiClient;
import com.bioinformatics.common.uniprot.UniProtApiPage;
import com.bioinformatics.common.uniprot.dto.UniProtEntry;
import com.bioinformatics.exportservice.client.GeneServiceClient;
import com.bioinformatics.exportservice.dto.DefaultExportFormat;
import com.bioinformatics.exportservice.dto.ExportPipelineCreateRequest;
import com.bioinformatics.exportservice.dto.ExportStatus;
import com.bioinformatics.exportservice.entity.ExportPipeline;
import com.bioinformatics.exportservice.repository.ExportJobExecutionRepository;
import com.bioinformatics.exportservice.repository.ExportPipelineRepository;
import com.bioinformatics.exportservice.service.ExportPipelineService;
import com.bioinformatics.gene.model.v1.GeneSearchRequest;
import com.bioinformatics.shared.models.security.UserPrincipal;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static com.bioinformatics.shared.models.security.Constants.API_DATA_PROVIDER;
import static com.bioinformatics.shared.models.security.Constants.POSTGRES_DATA_PROVIDER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;

/** Runs the real export job on PostgreSQL, in chunks of 2. Only gene-service and the UniProt API are stubbed. */
@SpringBootTest(properties = "app.export.batch.chunk-size=2")
class ExportJobIntegrationTest {

    private static final List<String> FIELDS = List.of("accession", "entryName", "length");
    private static final Duration LIMIT = Duration.ofSeconds(30);

    @TempDir
    static Path exportDir;

    @Autowired
    private ExportPipelineService service;
    @Autowired
    private ExportPipelineRepository pipelines;
    @Autowired
    private ExportJobExecutionRepository progress;
    @Autowired
    private ProteinEntryRepository proteins;
    @Autowired
    private JobRepository jobRepository;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private EntityManager entityManager;
    @Autowired
    private PlatformTransactionManager transactions;
    @MockitoSpyBean
    private ProteinEntryService proteinService;
    @MockitoBean
    private GeneServiceClient geneService;
    @MockitoBean
    private UniProtApiClient uniProt;

    @DynamicPropertySource
    static void exportDir(DynamicPropertyRegistry registry) {
        registry.add("app.export.temp-dir", exportDir::toString);
    }

    @BeforeEach
    void setUp() {
        progress.deleteAll();
        pipelines.deleteAll();
        proteins.deleteAll();
    }

    @ParameterizedTest
    @EnumSource(DefaultExportFormat.class)
    void exportsTheMatchingProteinsOfTheCatalog(DefaultExportFormat format) throws Exception {
        proteins.saveAll(IntStream.rangeClosed(1, 5).mapToObj(i -> protein("P0000" + i, true)).toList());
        proteins.save(protein("Q00001", false));
        when(geneService.countRequestRecords(any(), eq(POSTGRES_DATA_PROVIDER))).thenReturn(5L);

        var finished = export(format, POSTGRES_DATA_PROVIDER);

        assertThat(finished.getErrorMessage()).isNull();
        assertThat(finished.getStatus()).isEqualTo(ExportStatus.COMPLETED);
        assertThat(finished.getEstimatedRows()).isEqualTo(5);
        assertThat(finished.getActualRows()).isEqualTo(5);
        assertThat(finished.getDurationMs()).isNotNegative();

        var file = Path.of(finished.getFilePath());
        assertThat(finished.getFileSizeBytes()).isEqualTo(Files.size(file));
        assertThat(file.resolveSibling("segments")).doesNotExist();
        assertThat(rows(file, format)).containsExactlyInAnyOrder(
                "P00001|P00001_TEST|100", "P00002|P00002_TEST|100", "P00003|P00003_TEST|100",
                "P00004|P00004_TEST|100", "P00005|P00005_TEST|100");

        var status = service.getPipelineStatus(finished.getId(), user(POSTGRES_DATA_PROVIDER));
        assertThat(status.progressPercent()).isEqualTo(100);
        assertThat(status.chunksProcessed()).isEqualTo(3);
        assertThat(status.chunksTotal()).isEqualTo(3);
    }

    @Test
    void exportsEachProteinOnceWhenTheCatalogChangesBetweenPages() throws Exception {
        proteins.saveAll(IntStream.rangeClosed(1, 5).mapToObj(i -> protein("P0000" + i, true)).toList());
        when(geneService.countRequestRecords(any(), eq(POSTGRES_DATA_PROVIDER))).thenReturn(5L);
        doAnswer(call -> {
            var page = call.callRealMethod();
            // PostgreSQL stores an updated row in a new place, so an unordered read now returns it last.
            if (call.getArgument(1, Pageable.class).getPageNumber() == 0) {
                jdbc.update("UPDATE protein_entry SET organism_name = 'Human' WHERE accession = 'P00001'");
            }
            return page;
        }).when(proteinService).findAll(any(Specification.class), any(Pageable.class));

        var finished = export(DefaultExportFormat.CSV, POSTGRES_DATA_PROVIDER);

        assertThat(finished.getStatus()).isEqualTo(ExportStatus.COMPLETED);
        assertThat(rows(Path.of(finished.getFilePath()), DefaultExportFormat.CSV))
                .extracting(row -> row.split("\\|")[0])
                .containsExactly("P00001", "P00002", "P00003", "P00004", "P00005");
    }

    @ParameterizedTest
    @MethodSource("filtersWithSeveralMatchesPerProtein")
    void exportsAProteinThatMatchesTheFilterSeveralTimesOnce(GeneSearchRequest filter) throws Exception {
        saveThreeProteinsWithTwoFeaturesTermsAndKeywords();
        when(geneService.countRequestRecords(any(), eq(POSTGRES_DATA_PROVIDER))).thenReturn(3L);

        var finished = export(request(DefaultExportFormat.CSV, filter), POSTGRES_DATA_PROVIDER);

        assertThat(finished.getStatus()).isEqualTo(ExportStatus.COMPLETED);
        assertThat(rows(Path.of(finished.getFilePath()), DefaultExportFormat.CSV))
                .extracting(row -> row.split("\\|")[0])
                .containsExactly("P00001", "P00002", "P00003");
    }

    static Stream<GeneSearchRequest> filtersWithSeveralMatchesPerProtein() {
        return Stream.of(
                GeneSearchRequest.builder().featureType("DOMAIN").page(0).size(10).build(),
                GeneSearchRequest.builder().featureType("Domain [FT]").page(0).size(10).build(),
                GeneSearchRequest.builder().goAspect("P").page(0).size(10).build(),
                GeneSearchRequest.builder().keywords(List.of("kinase", "binding")).page(0).size(10).build());
    }

    @Test
    void exportsAllPagesOfTheUniProtApi() throws Exception {
        when(geneService.countRequestRecords(any(), eq(API_DATA_PROVIDER))).thenReturn(3L);
        when(uniProt.fetchPage(any(), isNull()))
                .thenReturn(UniProtApiPage.nextPage(List.of(uniProtEntry("P00001"), uniProtEntry("P00002")), "page-2", 3));
        when(uniProt.fetchPage(any(), eq("page-2")))
                .thenReturn(UniProtApiPage.lastPage(List.of(uniProtEntry("P00003")), 3));

        var finished = export(DefaultExportFormat.CSV, API_DATA_PROVIDER);

        assertThat(finished.getErrorMessage()).isNull();
        assertThat(finished.getStatus()).isEqualTo(ExportStatus.COMPLETED);
        assertThat(finished.getActualRows()).isEqualTo(3);
        assertThat(rows(Path.of(finished.getFilePath()), DefaultExportFormat.CSV))
                .extracting(row -> row.split("\\|")[0])
                .containsExactly("P00001", "P00002", "P00003");
    }

    @Test
    void failsWhenNothingMatches() {
        when(geneService.countRequestRecords(any(), any())).thenReturn(0L);

        var finished = export(DefaultExportFormat.CSV, POSTGRES_DATA_PROVIDER);

        assertThat(finished.getStatus()).isEqualTo(ExportStatus.FAILED);
        assertThat(finished.getErrorMessage()).contains("No data to export");
        assertThat(finished.getFilePath()).isNull();
    }

    @Test
    void failsWhenTheUniProtApiBreaksHalfway() {
        when(geneService.countRequestRecords(any(), any())).thenReturn(3L);
        when(uniProt.fetchPage(any(), isNull()))
                .thenReturn(UniProtApiPage.nextPage(List.of(uniProtEntry("P00001")), "page-2", 3));
        when(uniProt.fetchPage(any(), eq("page-2"))).thenThrow(new IllegalStateException("UniProt is unavailable"));

        var finished = export(DefaultExportFormat.CSV, API_DATA_PROVIDER);

        assertThat(finished.getStatus()).isEqualTo(ExportStatus.FAILED);
        assertThat(finished.getErrorMessage()).isNotBlank();
        assertThat(finished.getFilePath()).isNull();
    }

    @Test
    void deletingARunningExportStopsItsJob() throws Exception {
        var secondPageRequested = new CountDownLatch(1);
        var deleted = new CountDownLatch(1);
        when(geneService.countRequestRecords(any(), any())).thenReturn(1_000L);
        when(uniProt.fetchPage(any(), any())).thenAnswer(call -> {
            if (call.getArgument(1) != null) {
                secondPageRequested.countDown();
                deleted.await(30, TimeUnit.SECONDS);
            }
            // There is always a next page: only a stop can end this job.
            return UniProtApiPage.nextPage(
                    IntStream.range(0, 100).mapToObj(i -> uniProtEntry("P00001")).toList(), "next", 1_000);
        });
        var user = user(API_DATA_PROVIDER);
        var id = service.createPipeline(request(DefaultExportFormat.CSV), user).id();
        assertThat(secondPageRequested.await(30, TimeUnit.SECONDS)).isTrue();

        service.deletePipeline(id, user);
        deleted.countDown();

        var executionId = pipelines.findById(id).orElseThrow().getJobExecutionId();
        // The job can be STOPPED just before its listener ends the pipeline.
        await().atMost(LIMIT).untilAsserted(() -> {
            assertThat(jobRepository.getJobExecution(executionId).getStatus()).isEqualTo(BatchStatus.STOPPED);
            assertThat(pipelines.findById(id).orElseThrow().isTerminal()).isTrue();
        });
        var pipeline = pipelines.findById(id).orElseThrow();
        assertThat(pipeline.isDeleted()).isTrue();
        assertThat(pipeline.isCompleted()).isFalse();
    }

    private ExportPipeline export(DefaultExportFormat format, String provider) {
        return export(request(format), provider);
    }

    private ExportPipeline export(ExportPipelineCreateRequest request, String provider) {
        var id = service.createPipeline(request, user(provider)).id();
        return await().atMost(LIMIT).until(() -> pipelines.findById(id).orElseThrow(),
                pipeline -> pipeline.isTerminal() && jobEnded(pipeline));
    }

    /** The last step completes the pipeline just before the job itself ends. */
    private boolean jobEnded(ExportPipeline pipeline) {
        return !jobRepository.getJobExecution(pipeline.getJobExecutionId()).isRunning();
    }

    private static ExportPipelineCreateRequest request(DefaultExportFormat format) {
        return request(format, GeneSearchRequest.builder().reviewed(true).page(0).size(10).build());
    }

    private static ExportPipelineCreateRequest request(DefaultExportFormat format, GeneSearchRequest filter) {
        return new ExportPipelineCreateRequest("export", null, filter, format, FIELDS);
    }

    private static UserPrincipal user(String provider) {
        return new UserPrincipal("job_user", List.of("ROLE_USER"), provider);
    }

    private void saveThreeProteinsWithTwoFeaturesTermsAndKeywords() {
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            entityManager.createQuery("DELETE FROM GoTerm").executeUpdate();
            entityManager.createQuery("DELETE FROM Keyword").executeUpdate();
            var terms = Stream.of("GO:0000001", "GO:0000002")
                    .map(id -> GoTerm.builder().goId(id).aspect('P').description(id).build()).toList();
            var keywords = Stream.of("Kinase", "ATP-binding").map(name -> Keyword.builder().name(name).build()).toList();
            terms.forEach(entityManager::persist);
            keywords.forEach(entityManager::persist);
            IntStream.rangeClosed(1, 3).forEach(i -> {
                var protein = protein("P0000" + i, true);
                protein.getGoTerms().addAll(terms);
                protein.getKeywords().addAll(keywords);
                IntStream.of(10, 50).forEach(start -> protein.getFeatures().add(
                        ProteinFeature.builder().protein(protein).featureType("DOMAIN").startPos(start).build()));
                entityManager.persist(protein);
            });
        });
    }

    private static ProteinEntry protein(String accession, boolean reviewed) {
        var protein = new ProteinEntry();
        protein.setAccession(accession);
        protein.setEntryName(accession + "_TEST");
        protein.setReviewed(reviewed);
        protein.setOrganismName("Homo sapiens");
        protein.setTaxid(9606);
        protein.setLength(100);
        protein.setEvidenceLevel((short) 1);
        return protein;
    }

    private static UniProtEntry uniProtEntry(String accession) {
        return new UniProtEntry("UniProtKB reviewed (Swiss-Prot)", accession, accession + "_TEST", null, 0, null,
                "1: Evidence at protein level", null, null, null, null, null, null, List.of(), null, null);
    }

    /** Returns the data rows as {@code accession|entryName|length}, after checking the header. */
    private static List<String> rows(Path file, DefaultExportFormat format) throws Exception {
        var rows = new ArrayList<List<String>>();
        switch (format) {
            case CSV -> Files.readAllLines(file).forEach(line -> rows.add(List.of(line.replace("﻿", "").split(",", -1))));
            case TSV -> Files.readAllLines(file).forEach(line -> rows.add(List.of(line.split("\t", -1))));
            case EXCEL -> {
                try (var workbook = WorkbookFactory.create(file.toFile(), null, true)) {
                    var formatter = new DataFormatter();
                    workbook.getSheetAt(0).forEach(row -> rows.add(IntStream.range(0, FIELDS.size())
                            .mapToObj(i -> formatter.formatCellValue(row.getCell(i))).toList()));
                }
            }
            case JSON -> {
                rows.add(FIELDS);
                new ObjectMapper().readTree(file.toFile()).forEach(item ->
                        rows.add(FIELDS.stream().map(field -> item.get(field).asText()).toList()));
            }
        }
        assertThat(rows.getFirst()).isEqualTo(FIELDS);
        return rows.stream().skip(1).map(row -> String.join("|", row)).toList();
    }
}
