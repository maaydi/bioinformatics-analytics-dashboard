package com.bioinformatics.importservice.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.NonNull;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.launch.JobOperator;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static com.bioinformatics.importservice.dto.Constants.FILE_PATH;
import static com.bioinformatics.importservice.dto.Constants.IMPORT_JOB_ID;
import static com.bioinformatics.importservice.dto.Constants.UNIPROT_IMPORT_JOB;


@Component
@RequiredArgsConstructor
@Slf4j
public class JobRecoveryRunner implements ApplicationRunner {

    private final JobRepository jobRepository;
    private final JobOperator jobOperator;
    private final ImportJobRecoveryService importJobRecovery;


    /**
     * Restarts the last import if it did not complete.
     *
     * <p>Only its latest execution counts: an import that failed once and was then restarted successfully
     * is complete.
     */
    @Override
    public void run(@NonNull ApplicationArguments args) {
        var lastInstance = jobRepository.getLastJobInstance(UNIPROT_IMPORT_JOB.getKey());
        if (lastInstance == null) {
            return;
        }
        var execution = jobRepository.getLastJobExecution(lastInstance);
        if (execution == null || execution.getStatus() == BatchStatus.COMPLETED) {
            return;
        }
        // assert import job is saved in ImportJob table
        var importJobId = execution.getJobParameters().getString(IMPORT_JOB_ID.getKey());
        if (importJobId == null) {
            return;
        }
        var jobId = UUID.fromString(importJobId);

        var upload = execution.getJobParameters().getString(FILE_PATH.getKey());
        if (upload != null && Files.notExists(Path.of(upload))) {
            log.warn("Import {} cannot be restarted: its uploaded file is gone", jobId);
            importJobRecovery.markImportJobAsFailed(jobId);
            return;
        }

        log.info("Attempting to restart import {} with Batch Execution ID {}", jobId, execution.getId());
        try {
            jobOperator.restart(execution);
        } catch (Exception e) {
            log.error("Failed to restart import {} : {}", jobId, e.getMessage());
            importJobRecovery.markImportJobAsFailed(jobId);
        }
    }
}
