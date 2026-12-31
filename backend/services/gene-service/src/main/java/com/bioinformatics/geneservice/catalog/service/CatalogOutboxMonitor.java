package com.bioinformatics.geneservice.catalog.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.OffsetDateTime;

import static com.bioinformatics.shared.models.db.DbSchema.GENES_SCHEMA;

/**
 * Measures the outbox backlog for the gauges of {@link CatalogMetrics} (ARCH-002 task 4.11).
 *
 * <p>{@code CatalogOutboxConfig} runs it every {@code catalog.outbox.metrics-interval}, on every instance, also when
 * the relay is disabled there. One query reads the unpublished rows. It runs outside a transaction, so it uses the
 * primary database and not a replica that may lag behind.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class CatalogOutboxMonitor {

    private static final String BACKLOG_SQL = "SELECT COUNT(*) FILTER (WHERE failed_at IS NULL), "
            + "MIN(occurred_at) FILTER (WHERE failed_at IS NULL), COUNT(*) FILTER (WHERE failed_at IS NOT NULL) "
            + "FROM " + GENES_SCHEMA + ".catalog_outbox WHERE published_at IS NULL";

    private final JdbcTemplate jdbcTemplate;
    private final CatalogMetrics metrics;

    private volatile boolean failing;

    public void sample() {
        try {
            jdbcTemplate.query(BACKLOG_SQL, rs -> {
                var oldest = rs.getObject(2, OffsetDateTime.class);
                metrics.recordBacklog(rs.getLong(1), oldest == null ? null : oldest.toInstant(), rs.getLong(3),
                        Instant.now());
            });
            if (failing) {
                failing = false;
                log.info("[OUTBOX] Backlog can be measured again");
            }
        } catch (DataAccessException e) {
            metrics.recordBacklogUnknown();
            if (!failing) {
                failing = true;
                log.warn("[OUTBOX] Cannot measure the backlog: {}", e.toString());
            }
        }
    }
}
