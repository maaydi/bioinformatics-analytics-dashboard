package com.bioinformatics.geneservice.catalog.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;

import static com.bioinformatics.shared.models.db.DbSchema.GENES_SCHEMA;

/**
 * JPA entity for the {@code catalog_outbox} transactional outbox table.
 *
 * <p>Each row represents a domain event that must be published to Kafka.
 * The relay polls unpublished rows (partial index on {@code published_at IS NULL}),
 * publishes them, and sets {@code published_at} after broker acknowledgement. It sets
 * {@code failed_at} on a row that it gave up on after too many attempts.
 *
 * <p>At-least-once delivery: consumers deduplicate by event ID in the payload.
 *
 * @see <a href="{@docRoot}/documentation/domain-model.md">Domain model</a>
 */
@Entity
@Table(schema = GENES_SCHEMA, name = "catalog_outbox")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CatalogOutbox {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "catalog_outbox_seq")
    @SequenceGenerator(name = "catalog_outbox_seq", schema = GENES_SCHEMA, sequenceName = "catalog_outbox_seq", allocationSize = 500)
    private Long id;

    @Column(name = "aggregate_type", nullable = false)
    private String aggregateType;

    @Column(name = "aggregate_id", nullable = false)
    private String aggregateId;

    @Column(name = "aggregate_version")
    private Long aggregateVersion;

    @Column(name = "event_type", nullable = false)
    private String eventType;

    @Column(nullable = false)
    private String topic;

    @Column(name = "message_key", nullable = false)
    private String messageKey;

    @Column(nullable = false, columnDefinition = "jsonb")
    @JdbcTypeCode(SqlTypes.JSON)
    private String payload;

    @Column(name = "correlation_id")
    private String correlationId;

    @Column(name = "occurred_at", nullable = false, updatable = false)
    private Instant occurredAt;

    @Column(name = "published_at")
    private Instant publishedAt;

    @Builder.Default
    @Column(nullable = false)
    private Integer attempts = 0;

    @Column(name = "last_error")
    private String lastError;

    @Column(name = "next_attempt_at")
    private Instant nextAttemptAt;

    @Column(name = "failed_at")
    private Instant failedAt;

    @PrePersist
    void onCreate() {
        if (occurredAt == null) {
            occurredAt = Instant.now();
        }
    }
}

