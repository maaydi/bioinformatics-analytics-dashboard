package com.bioinformatics.exportservice.service;

import com.bioinformatics.exportservice.config.ApplicationProperties;
import com.bioinformatics.exportservice.entity.ExportPipeline;
import com.bioinformatics.exportservice.repository.ExportJobExecutionRepository;
import com.bioinformatics.exportservice.repository.ExportPipelineRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

/**
 * Removes the files and records of pipelines that were deleted longer ago than the retention time.
 *
 * <p>It has no lower limit on the deletion date, so it also catches what was missed while the service was down.
 * Each pipeline is handled on its own: one that fails is kept and tried again at the next run.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class ExportCleanupJob {

    private final ExportFileStorageService storageService;
    private final ApplicationProperties applicationProperties;
    private final ExportPipelineRepository exportPipelineRepository;
    private final ExportJobExecutionRepository exportJobExecutionRepository;
    private final JobRepository jobRepository;

    @Scheduled(fixedDelayString = "${app.export.cleanup.interval:1d}")
    public void cleanDeletedPipelineFiles() {
        var expiry = Instant.now().minus(applicationProperties.export().cleanup().retentionDays(), ChronoUnit.DAYS);
        exportPipelineRepository.findAllByDeletedAtBefore(expiry).forEach(this::cleanUp);
    }

    private void cleanUp(ExportPipeline pipeline) {
        try {
            // The pipeline goes last: without its record, nothing would try again.
            storageService.deletePipelineDirectory(pipeline.getUserId(), pipeline.getId());
            deleteBatchRecord(pipeline.getJobExecutionId());
            exportJobExecutionRepository.deleteByPipelineId(pipeline.getId());
            exportPipelineRepository.deleteById(pipeline.getId());
            log.info("[EXPORT_CLEANUP] Deleted pipeline removed - ID={}, deletedAt={}", pipeline.getId(), pipeline.getDeletedAt());
        } catch (Exception e) {
            log.warn("[EXPORT_CLEANUP] Could not remove deleted pipeline, trying again at the next run - ID={}", pipeline.getId(), e);
        }
    }

    private void deleteBatchRecord(Long jobExecutionId) {
        if (jobExecutionId == null) {
            return;
        }
        try {
            var execution = jobRepository.getJobExecution(jobExecutionId);
            if (execution != null) {
                jobRepository.deleteJobExecution(execution);
            }
        } catch (EmptyResultDataAccessException e) {
            log.debug("[EXPORT_CLEANUP] Batch record already gone - executionId={}", jobExecutionId);
        }
    }

}
