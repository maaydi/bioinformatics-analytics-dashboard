package com.bioinformatics.geneservice.catalog.service;

import com.bioinformatics.geneservice.catalog.repository.CatalogOutboxRepository;
import com.bioinformatics.geneservice.config.CatalogOutboxProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.Instant;

/**
 * Deletes outbox rows that were published longer ago than the retention time (ARCH-002 task 4.7).
 *
 * <p>Rows that were never published are kept, whatever their age, including the ones the relay gave up on.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class CatalogOutboxCleanup {

    /**
     * Rows deleted in one transaction: a full import leaves about 570,000 rows that expire together.
     */
    static final int DELETE_BATCH_SIZE = 5_000;

    private final CatalogOutboxRepository outbox;
    private final CatalogOutboxProperties properties;

    /**
     * @return the number of deleted rows
     */
    public long deleteExpired() {
        var cutoff = Instant.now().minus(properties.retention());
        long total = 0;
        int deleted;
        do {
            deleted = outbox.deletePublishedBefore(cutoff, DELETE_BATCH_SIZE);
            total += deleted;
        } while (deleted == DELETE_BATCH_SIZE);
        if (total > 0) {
            log.info("[OUTBOX] Deleted {} row(s) published before {}", total, cutoff);
        }
        return total;
    }
}
