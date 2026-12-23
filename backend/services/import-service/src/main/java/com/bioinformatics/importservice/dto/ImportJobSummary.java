package com.bioinformatics.importservice.dto;

import java.time.Instant;

public record ImportJobSummary(String id, ImportStatus status, String fileName, int progressPercent, int entryCount,
                               int skippedExisting, int skippedInvalid,
                               long durationMs,
                               Instant createdAt, Instant completedAt, String errorMessage) {
}
