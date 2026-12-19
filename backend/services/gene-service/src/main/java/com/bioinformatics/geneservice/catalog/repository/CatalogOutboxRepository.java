package com.bioinformatics.geneservice.catalog.repository;

import com.bioinformatics.geneservice.catalog.entity.CatalogOutbox;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.List;

/**
 * Spring Data JPA repository for {@link CatalogOutbox}.
 *
 * <p>The relay polls unpublished rows using {@code FOR UPDATE SKIP LOCKED} so that
 * multiple gene-service instances can safely relay without a distributed lock.
 */
public interface CatalogOutboxRepository extends JpaRepository<CatalogOutbox, Long> {

    /**
     * Locks a batch of unpublished outbox rows in id order, skipping rows already
     * locked by another relay instance.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT o FROM CatalogOutbox o
            WHERE o.publishedAt IS NULL
            ORDER BY o.id
            """)
    List<CatalogOutbox> findUnpublished(Pageable pageable);

    /**
     * Deletes published rows older than the retention cutoff.
     */
    void deleteByPublishedAtBefore(Instant cutoff);

    long countByPublishedAtIsNull();

    @Query("""
            SELECT MIN(o.occurredAt) FROM CatalogOutbox o
            WHERE o.publishedAt IS NULL
            """)
    Instant findOldestUnpublishedOccurredAt();
}

