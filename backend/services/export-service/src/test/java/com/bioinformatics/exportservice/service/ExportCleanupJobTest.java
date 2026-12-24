package com.bioinformatics.exportservice.service;

import com.bioinformatics.exportservice.batch.ExportJobExecutor;
import com.bioinformatics.exportservice.dto.DefaultExportFormat;
import com.bioinformatics.exportservice.dto.ExportStatus;
import com.bioinformatics.exportservice.entity.ExportJobExecution;
import com.bioinformatics.exportservice.entity.ExportPipeline;
import com.bioinformatics.exportservice.repository.ExportJobExecutionRepository;
import com.bioinformatics.exportservice.repository.ExportPipelineRepository;
import com.bioinformatics.gene.model.v1.GeneSearchRequest;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.infrastructure.item.ExecutionContext;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;

/** Retention is 30 days here. */
@SpringBootTest(properties = "app.export.cleanup.retention-days=30")
class ExportCleanupJobTest {

    private static final String USER = "cleanup_user";

    @TempDir
    static Path exportDir;

    @Autowired
    private ExportCleanupJob cleanupJob;
    @Autowired
    private ExportPipelineRepository pipelines;
    @Autowired
    private ExportJobExecutionRepository progress;
    @Autowired
    private JobRepository jobRepository;
    @MockitoSpyBean
    private ExportFileStorageService storage;
    @MockitoBean
    private ExportJobExecutor executor;

    @DynamicPropertySource
    static void exportDir(DynamicPropertyRegistry registry) {
        registry.add("app.export.temp-dir", exportDir::toString);
    }

    @BeforeEach
    void setUp() {
        progress.deleteAll();
        pipelines.deleteAll();
    }

    @Test
    void deletesFilesAndRecordsOnceTheRetentionIsOver() throws Exception {
        var expired = pipelineDeleted(Duration.ofDays(31));
        var missedForLong = pipelineDeleted(Duration.ofDays(400));

        cleanupJob.cleanDeletedPipelineFiles();

        for (var pipeline : List.of(expired, missedForLong)) {
            assertThat(directory(pipeline)).doesNotExist();
            assertThat(pipelines.findById(pipeline.getId())).isEmpty();
            assertThat(progress.findByPipelineId(pipeline.getId())).isEmpty();
            assertThatThrownBy(() -> jobRepository.getJobExecution(pipeline.getJobExecutionId()))
                    .isInstanceOf(EmptyResultDataAccessException.class);
        }
    }

    @Test
    void keepsRecentlyDeletedAndActivePipelines() throws Exception {
        var recent = pipelineDeleted(Duration.ofDays(29));
        var active = pipelineDeleted(null);

        cleanupJob.cleanDeletedPipelineFiles();

        for (var pipeline : List.of(recent, active)) {
            assertThat(directory(pipeline)).exists();
            assertThat(pipelines.findById(pipeline.getId())).isPresent();
        }
    }

    @Test
    void keepsTheRecordForTheNextRunWhenTheFilesCannotBeDeleted() throws Exception {
        var locked = pipelineDeleted(Duration.ofDays(31));
        var other = pipelineDeleted(Duration.ofDays(31));
        doThrow(new IOException("file is locked")).when(storage).deletePipelineDirectory(USER, locked.getId());

        cleanupJob.cleanDeletedPipelineFiles();

        assertThat(pipelines.findById(locked.getId())).isPresent();
        assertThat(pipelines.findById(other.getId())).isEmpty();
    }

    @Test
    void deletesAPipelineWhoseBatchRecordIsMissing() throws Exception {
        var neverStarted = pipelineDeleted(Duration.ofDays(31));
        neverStarted.setJobExecutionId(null);
        pipelines.save(neverStarted);
        var recordGone = pipelineDeleted(Duration.ofDays(31));
        recordGone.setJobExecutionId(999_999L);
        pipelines.save(recordGone);

        cleanupJob.cleanDeletedPipelineFiles();

        assertThat(pipelines.findAll()).isEmpty();
    }

    private ExportPipeline pipelineDeleted(Duration ago) throws Exception {
        var parameters = new JobParameters();
        var instance = jobRepository.createJobInstance("cleanup-test-" + UUID.randomUUID(), parameters);
        var execution = jobRepository.createJobExecution(instance, parameters, new ExecutionContext());

        var pipeline = pipelines.save(ExportPipeline.builder()
                .userId(USER)
                .name("export")
                .filterJson(GeneSearchRequest.builder().accession("P12345").build())
                .format(DefaultExportFormat.CSV)
                .fieldSchema(new ObjectMapper().valueToTree(List.of("accession")))
                .status(ExportStatus.COMPLETED)
                .jobExecutionId(execution.getId())
                .deletedAt(ago == null ? null : Instant.now().minus(ago))
                .build());
        progress.save(ExportJobExecution.builder()
                .pipeline(pipeline)
                .jobExecutionId(execution.getId())
                .chunksProcessed(1)
                .build());
        Files.writeString(storage.createPipelineDirectory(USER, pipeline.getId()).resolve("export.csv"), "accession");
        return pipeline;
    }

    private static Path directory(ExportPipeline pipeline) {
        return exportDir.resolve(USER).resolve(String.valueOf(pipeline.getId()));
    }
}
