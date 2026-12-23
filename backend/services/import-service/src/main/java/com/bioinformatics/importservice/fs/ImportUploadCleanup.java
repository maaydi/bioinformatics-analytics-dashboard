package com.bioinformatics.importservice.fs;

import com.bioinformatics.importservice.config.ApplicationProperties;
import com.bioinformatics.importservice.dto.Constants;
import com.bioinformatics.importservice.dto.ImportStatus;
import com.bioinformatics.importservice.repository.ImportJobRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.listener.JobExecutionListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Deletes uploaded files that are no longer needed.
 *
 * <p>The file of a completed import is deleted right away. The file of a failed import is needed to restart it
 * when the service starts, so it is kept for the retention time.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class ImportUploadCleanup implements JobExecutionListener {

    /** The names given by {@code ImportService}. Anything else in the folder is not ours to delete. */
    private static final Pattern STORED_UPLOAD = Pattern.compile("\\p{XDigit}{8}(-\\p{XDigit}{4}){3}-\\p{XDigit}{12}\\.\\w+");

    private final ApplicationProperties properties;
    private final ImportJobRepository importJobs;

    @Override
    public void afterJob(JobExecution jobExecution) {
        var path = jobExecution.getJobParameters().getString(Constants.FILE_PATH.getKey());
        if (path != null && jobExecution.getStatus() == BatchStatus.COMPLETED) {
            delete(Path.of(path));
        }
    }

    @Scheduled(fixedDelayString = "${app.import-config.cleanup.interval:1d}")
    public void deleteExpiredUploads() {
        // An import can be running, or interrupted and waiting for its restart. Both still need their file.
        if (!importJobs.findByStatus(ImportStatus.RUNNING).isEmpty()) {
            log.debug("[UPLOAD_CLEANUP] An import is running - trying again at the next run");
            return;
        }
        var folder = Path.of(properties.importConfig().tempDir());
        if (!Files.isDirectory(folder)) {
            return;
        }
        var expiry = Instant.now().minus(properties.importConfig().cleanup().retention());
        try {
            expiredUploads(folder, expiry).forEach(this::delete);
        } catch (IOException e) {
            log.warn("[UPLOAD_CLEANUP] Could not read the upload folder '{}'", folder, e);
        }
    }

    private static List<Path> expiredUploads(Path folder, Instant expiry) throws IOException {
        try (var files = Files.list(folder)) {
            return files
                    .filter(file -> STORED_UPLOAD.matcher(file.getFileName().toString()).matches())
                    .filter(Files::isRegularFile)
                    .filter(file -> Instant.ofEpochMilli(file.toFile().lastModified()).isBefore(expiry))
                    .toList();
        }
    }

    /** A file that cannot be deleted must not fail the import. The scheduled run tries again later. */
    private void delete(Path file) {
        try {
            if (Files.deleteIfExists(file)) {
                log.info("[UPLOAD_CLEANUP] Upload deleted - path='{}'", file);
            }
        } catch (IOException e) {
            log.warn("[UPLOAD_CLEANUP] Could not delete the upload '{}'", file, e);
        }
    }
}
