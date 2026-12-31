package com.bioinformatics.geneservice.catalog.repository;

import com.bioinformatics.geneservice.catalog.entity.CatalogOutbox;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

import static com.bioinformatics.shared.models.db.DbSchema.GENES_SCHEMA;

/**
 * Spring Data JPA repository for {@link CatalogOutbox}.
 */
public interface CatalogOutboxRepository extends JpaRepository<CatalogOutbox, Long> {

    /**
     * Locks the next rows to publish, in ID order. Rows locked by another relay instance are skipped.
     *
     * <p>A row is left out while an older row of the same aggregate is still waiting, also when another instance
     * holds that one. Otherwise two instances, or a retry, could publish the revisions of a protein in the wrong
     * order, and the compacted topic would keep the old one. A row that the relay gave up on does not hold up the
     * newer ones, because each event contains the full state.
     */
    default List<CatalogOutbox> lockNextBatch(Instant now, int limit) {
        readInIndexOrder();
        return selectNextBatchForUpdate(now, limit);
    }

    /**
     * Makes PostgreSQL read the rows in the order of the ID index, for the rest of this transaction. During a bulk
     * import its statistics are out of date: it expects a few waiting rows, and would read and sort all of them for
     * each batch.
     */
    @Query(value = "SELECT set_config('enable_sort', 'off', true)", nativeQuery = true)
    String readInIndexOrder();

    /**
     * Use {@link #lockNextBatch}.
     *
     * <p>{@code COALESCE} keeps PostgreSQL from using the index on unpublished rows to look for older ones. With the
     * same outdated statistics it would read that whole index for each row of the batch.
     */
    @Query(value = "SELECT o.* FROM " + GENES_SCHEMA + ".catalog_outbox o "
            + "WHERE o.published_at IS NULL AND o.failed_at IS NULL "
            + "AND (o.next_attempt_at IS NULL OR o.next_attempt_at <= :now) "
            + "AND NOT EXISTS (SELECT 1 FROM " + GENES_SCHEMA + ".catalog_outbox older "
            + "WHERE older.aggregate_type = o.aggregate_type AND older.aggregate_id = o.aggregate_id "
            + "AND older.id < o.id AND COALESCE(older.published_at, older.failed_at) IS NULL) "
            + "ORDER BY o.id LIMIT :limit FOR UPDATE OF o SKIP LOCKED",
            nativeQuery = true)
    List<CatalogOutbox> selectNextBatchForUpdate(@Param("now") Instant now, @Param("limit") int limit);

    @Modifying
    @Query("""
            UPDATE CatalogOutbox o
            SET o.publishedAt = :publishedAt, o.nextAttemptAt = NULL, o.lastError = NULL
            WHERE o.id IN :ids
            """)
    void markPublished(@Param("ids") Collection<Long> ids, @Param("publishedAt") Instant publishedAt);

    @Modifying
    @Query("""
            UPDATE CatalogOutbox o
            SET o.attempts = :attempts, o.lastError = :error, o.nextAttemptAt = :nextAttemptAt
            WHERE o.id = :id
            """)
    void scheduleRetry(@Param("id") Long id, @Param("attempts") int attempts, @Param("error") String error,
                       @Param("nextAttemptAt") Instant nextAttemptAt);

    @Modifying
    @Query("""
            UPDATE CatalogOutbox o
            SET o.attempts = :attempts, o.lastError = :error, o.nextAttemptAt = NULL, o.failedAt = :failedAt
            WHERE o.id = :id
            """)
    void markFailed(@Param("id") Long id, @Param("attempts") int attempts, @Param("error") String error,
                    @Param("failedAt") Instant failedAt);

    /**
     * Deletes up to {@code limit} rows that were published before the cutoff, in its own transaction.
     *
     * @return the number of deleted rows
     */
    @Transactional
    @Modifying
    @Query(value = "DELETE FROM " + GENES_SCHEMA + ".catalog_outbox WHERE id IN ("
            + "SELECT id FROM " + GENES_SCHEMA + ".catalog_outbox WHERE published_at < :cutoff "
            + "ORDER BY published_at LIMIT :limit FOR UPDATE SKIP LOCKED)",
            nativeQuery = true)
    int deletePublishedBefore(@Param("cutoff") Instant cutoff, @Param("limit") int limit);

    long countByPublishedAtIsNull();

    @Query("""
            SELECT MIN(o.occurredAt) FROM CatalogOutbox o
            WHERE o.publishedAt IS NULL
            """)
    Instant findOldestUnpublishedOccurredAt();
}
