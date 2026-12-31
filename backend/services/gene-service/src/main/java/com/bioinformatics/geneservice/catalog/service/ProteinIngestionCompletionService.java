package com.bioinformatics.geneservice.catalog.service;

import com.bioinformatics.common.correlation.CorrelationContext;
import com.bioinformatics.common.exception.ResourceNotFoundException;
import com.bioinformatics.gene.model.v1.IngestionCompletion;
import com.bioinformatics.gene.model.v1.event.CatalogActor;
import com.bioinformatics.gene.model.v1.event.ProteinIngestionCompletedPayload;
import com.bioinformatics.geneservice.catalog.entity.ProteinIngestion;
import com.bioinformatics.geneservice.catalog.repository.ProteinIngestionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

/**
 * Ends an ingestion (ARCH-002 §3.3, task 4.9).
 *
 * <p>The new status and the completion event are committed together. The caches are cleared after the commit, and a
 * failure there does not undo it.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class ProteinIngestionCompletionService {

    private final ProteinIngestionRepository ingestions;
    private final CatalogOutboxWriter outboxWriter;
    private final CatalogCacheEvictor cacheEvictor;
    private final TransactionTemplate transactions;

    /**
     * Completes the ingestion. A repeated call returns the same result without a second event. It clears the caches
     * again, because the first call may have failed to do so.
     *
     * @param actor who completes the ingestion, for the event
     * @throws ResourceNotFoundException if no chunk was received for this ingestion
     * @throws ResponseStatusException   503 if the caches could not be cleared; the ingestion is completed, and the
     *                                   caller should try again
     */
    public IngestionCompletion complete(String ingestionId, CatalogActor actor) {
        var completion = transactions.execute(_ -> markCompleted(ingestionId, actor));
        try {
            cacheEvictor.evictAll();
        } catch (DataAccessException e) {
            log.error("[INGESTION] {} is completed, but the catalog caches could not be cleared", ingestionId, e);
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "The ingestion is completed, but the catalog caches could not be cleared. Try again.", e);
        }
        return completion;
    }

    private IngestionCompletion markCompleted(String ingestionId, CatalogActor actor) {
        var ingestion = ingestions.findByIdForUpdate(ingestionId)
                .orElseThrow(() -> new ResourceNotFoundException("Ingestion not found: " + ingestionId));
        if (ProteinIngestion.STATUS_COMPLETED.equals(ingestion.getStatus())) {
            return toCompletion(ingestion);
        }

        ingestion.setStatus(ProteinIngestion.STATUS_COMPLETED);
        // PostgreSQL stores microseconds, and a repeated call must return the same time.
        ingestion.setCompletedAt(Instant.now().truncatedTo(ChronoUnit.MICROS));
        var completion = toCompletion(ingestion);
        outboxWriter.writeIngestionCompleted(toPayload(completion), CorrelationContext.currentOrNew(), actor);
        log.info("[INGESTION] {} completed: created={} updated={} unchanged={} stale={} rejected={}", ingestionId,
                completion.created(), completion.updated(), completion.unchanged(), completion.stale(),
                completion.rejected());
        return completion;
    }

    private static IngestionCompletion toCompletion(ProteinIngestion ingestion) {
        return new IngestionCompletion(ingestion.getId(), ingestion.getSourceType(), ingestion.getCreatedCount(),
                ingestion.getUpdatedCount(), ingestion.getUnchangedCount(), ingestion.getStaleCount(),
                ingestion.getRejectedCount(), ingestion.getCompletedAt());
    }

    private static ProteinIngestionCompletedPayload toPayload(IngestionCompletion completion) {
        return new ProteinIngestionCompletedPayload(completion.ingestionId(), completion.sourceType(),
                completion.created(), completion.updated(), completion.unchanged(), completion.stale(),
                completion.rejected(), completion.completedAt());
    }
}
