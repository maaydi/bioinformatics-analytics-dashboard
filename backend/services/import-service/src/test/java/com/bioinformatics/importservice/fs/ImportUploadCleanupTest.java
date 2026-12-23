package com.bioinformatics.importservice.fs;

import com.bioinformatics.importservice.config.ApplicationProperties;
import com.bioinformatics.importservice.dto.ImportStatus;
import com.bioinformatics.importservice.entity.ImportJob;
import com.bioinformatics.importservice.repository.ImportJobRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ImportUploadCleanupTest {

    @Mock
    private ImportJobRepository importJobs;
    @TempDir
    private Path uploads;
    private ImportUploadCleanup cleanup;

    @BeforeEach
    void setUp() {
        cleanup = cleanupOf(uploads);
    }

    @Test
    void deletesOnlyUploadsOlderThanTheRetention() throws IOException {
        var expired = file(UUID.randomUUID() + ".dat", Duration.ofDays(8));
        var recent = file(UUID.randomUUID() + ".dat", Duration.ofDays(6));

        cleanup.deleteExpiredUploads();

        assertThat(expired).doesNotExist();
        assertThat(recent).exists();
    }

    @Test
    void keepsFilesThatAreNotStoredUploads() throws IOException {
        var other = file("uniprot_sprot.dat", Duration.ofDays(100));

        cleanup.deleteExpiredUploads();

        assertThat(other).exists();
    }

    @Test
    void keepsEverythingWhileAnImportIsRunning() throws IOException {
        var expired = file(UUID.randomUUID() + ".dat", Duration.ofDays(8));
        when(importJobs.findByStatus(ImportStatus.RUNNING)).thenReturn(List.of(new ImportJob()));

        cleanup.deleteExpiredUploads();

        assertThat(expired).exists();
    }

    @Test
    void doesNothingBeforeTheFolderExists() {
        assertThatCode(() -> cleanupOf(uploads.resolve("missing")).deleteExpiredUploads()).doesNotThrowAnyException();
    }

    private ImportUploadCleanup cleanupOf(Path folder) {
        var config = new ApplicationProperties.ImportConfig(folder.toString(), List.of("dat"), null,
                new ApplicationProperties.Cleanup(Duration.ofDays(7), Duration.ofDays(1)));
        return new ImportUploadCleanup(new ApplicationProperties(config, null), importJobs);
    }

    private Path file(String name, Duration age) throws IOException {
        var file = Files.writeString(uploads.resolve(name), "entry");
        return Files.setLastModifiedTime(file, FileTime.from(Instant.now().minus(age)));
    }
}
