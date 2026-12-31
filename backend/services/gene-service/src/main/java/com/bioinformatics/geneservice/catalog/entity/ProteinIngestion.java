package com.bioinformatics.geneservice.catalog.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

import static com.bioinformatics.shared.models.db.DbSchema.GENES_SCHEMA;

/**
 * JPA entity for the {@code protein_ingestion} ledger table.
 *
 * <p>Tracks each ingestion batch: source, counters, and lifecycle status.
 * The ID is the external ingestion identifier (import job ID), stored as text.
 *
 * @see <a href="{@docRoot}/documentation/domain-model.md">Domain model</a>
 */
@Entity
@Table(schema = GENES_SCHEMA, name = "protein_ingestion")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ProteinIngestion {

    /**
     * {@link #status} after the completion call. The ingestion takes no more chunks.
     */
    public static final String STATUS_COMPLETED = "COMPLETED";

    @Id
    @Column(nullable = false)
    private String id;

    @Column(name = "source_service", nullable = false)
    private String sourceService;

    @Column(name = "source_type", nullable = false)
    private String sourceType;

    @Column(name = "initiated_by")
    private String initiatedBy;

    @Builder.Default
    @Column(nullable = false)
    private String status = "IN_PROGRESS";

    @Builder.Default
    @Column(name = "created_count", nullable = false)
    private Integer createdCount = 0;

    @Builder.Default
    @Column(name = "updated_count", nullable = false)
    private Integer updatedCount = 0;

    @Builder.Default
    @Column(name = "unchanged_count", nullable = false)
    private Integer unchangedCount = 0;

    @Builder.Default
    @Column(name = "stale_count", nullable = false)
    private Integer staleCount = 0;

    @Builder.Default
    @Column(name = "rejected_count", nullable = false)
    private Integer rejectedCount = 0;

    @Column(name = "started_at", nullable = false, updatable = false)
    private Instant startedAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    @PrePersist
    void onCreate() {
        if (startedAt == null) {
            startedAt = Instant.now();
        }
    }
}

