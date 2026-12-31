package com.bioinformatics.geneservice.catalog.service;

import com.bioinformatics.gene.model.v1.event.CatalogActor;
import com.bioinformatics.gene.model.v1.event.CatalogEvent;
import com.bioinformatics.gene.model.v1.event.CatalogTopics;
import com.bioinformatics.geneservice.catalog.entity.ProteinEntry;
import com.bioinformatics.geneservice.catalog.entity.ProteinEntryChangedPayloadFactory;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.NonNull;
import org.springframework.jdbc.core.BatchPreparedStatementSetter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static com.bioinformatics.shared.models.db.DbSchema.GENES_SCHEMA;

/**
 * Writes {@code catalog_outbox} rows for entry-change events in a single JDBC
 * batch, inside the caller's transaction (ARCH-002 §3.2, §3.4, task 4.5).
 *
 * <p>One row per material change ({@code CREATED} / {@code UPDATED}); no-op
 * outcomes ({@code UNCHANGED} / {@code STALE}) produce no row. The payload is
 * the §3.4 envelope: a post-merge state snapshot of analytics-relevant fields
 * (no raw sequence), {@code aggregateVersion} = the entry's new
 * {@code revision}, keyed by accession. The relay (task 4.7) publishes rows
 * after commit, so a rolled-back chunk leaves no outbox row.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class CatalogOutboxWriter {

    /** Event type for a newly created entry. */
    public static final String EVENT_CREATED = "CREATED";
    /** Event type for a materially changed existing entry. */
    public static final String EVENT_UPDATED = "UPDATED";
    /** Aggregate type recorded for entry-change events. */
    public static final String AGGREGATE_TYPE_PROTEIN_ENTRY = "PROTEIN_ENTRY";
    /** Envelope schema version for catalog events. */
    public static final int SCHEMA_VERSION = 1;

    private static final String INSERT_SQL = """
            INSERT INTO %s.catalog_outbox
                (aggregate_type, aggregate_id, aggregate_version, event_type, topic,
                 message_key, payload, correlation_id, occurred_at, published_at,
                 attempts, last_error)
            VALUES (?, ?, ?, ?, ?, ?, ?::jsonb, ?, ?, NULL, 0, NULL)
            """.formatted(GENES_SCHEMA);

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;

    /**
     * Batch-inserts one outbox row per changed entry.
     *
     * @param changedEntries entries whose merge produced a material change, in
     *                       accession order; each entry's {@code revision} must
     *                       already have been incremented by the caller
     * @param eventType      {@link #EVENT_CREATED} or {@link #EVENT_UPDATED}
     * @param correlationId  correlation ID propagated from the ingestion request
     * @param actor          who caused the changes, for the event envelope
     * @param occurredAt     event time-shared by the whole chunk
     * @return the number of outbox rows written
     */
    public int writeEntryChanged(List<ProteinEntry> changedEntries, String eventType,
                                 String correlationId, CatalogActor actor, Instant occurredAt) {
        if (changedEntries.isEmpty()) {
            return 0;
        }
        var payloads = new ArrayList<String>(changedEntries.size());
        for (var entry : changedEntries) {
            payloads.add(serialize(entry.getAccession(), new CatalogEvent<>(
                    UUID.randomUUID(),
                    eventType,
                    SCHEMA_VERSION,
                    occurredAt,
                    entry.getRevision(),
                    correlationId,
                    actor,
                    ProteinEntryChangedPayloadFactory.from(entry))));
        }
        var updated = jdbcTemplate.batchUpdate(INSERT_SQL, new BatchPreparedStatementSetter() {
            @Override
            public void setValues(@NonNull PreparedStatement ps, int i) throws SQLException {
                var entry = changedEntries.get(i);
                ps.setString(1, AGGREGATE_TYPE_PROTEIN_ENTRY);
                ps.setString(2, entry.getAccession());
                ps.setLong(3, entry.getRevision());
                ps.setString(4, eventType);
                ps.setString(5, CatalogTopics.PROTEIN_ENTRY_CHANGED);
                ps.setString(6, entry.getAccession());
                ps.setString(7, payloads.get(i));
                if (correlationId == null) {
                    ps.setNull(8, Types.VARCHAR);
                } else {
                    ps.setString(8, correlationId);
                }
                ps.setObject(9, occurredAt.atOffset(ZoneOffset.UTC), Types.TIMESTAMP_WITH_TIMEZONE);
            }

            @Override
            public int getBatchSize() {
                return changedEntries.size();
            }
        });
        log.debug("Wrote {} outbox row(s) for {} events (correlationId={})",
                updated.length, eventType, correlationId);
        return updated.length;
    }


    private String serialize(String accession, CatalogEvent<?> event) {
        try {
            return objectMapper.writeValueAsString(event);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize catalog event for accession "
                    + accession, e);
        }
    }
}
