package com.bioinformatics.geneservice.catalog.repository;

import com.bioinformatics.geneservice.catalog.entity.ProteinIngestion;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

import static com.bioinformatics.shared.models.db.DbSchema.GENES_SCHEMA;

/**
 * Spring Data JPA repository for {@link ProteinIngestion}.
 *
 * <p>The ingestion ledger is catalog-owned by gene-service. The ID is the external
 * ingestion identifier (import job ID).
 */
public interface ProteinIngestionRepository extends JpaRepository<ProteinIngestion, String> {

    Optional<ProteinIngestion> findById(String id);

    boolean existsById(String id);

    /**
     * Locks the ledger row, so that only one of several completion calls at the same time does the work.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT i FROM ProteinIngestion i WHERE i.id = :id")
    Optional<ProteinIngestion> findByIdForUpdate(@Param("id") String id);

    /**
     * Adds the ledger row unless it exists, so that two first chunks at the same time are safe.
     */
    @Modifying
    @Query(value = "INSERT INTO " + GENES_SCHEMA + ".protein_ingestion (id, source_service, source_type, initiated_by) "
            + "VALUES (:id, :sourceService, :sourceType, :initiatedBy) ON CONFLICT (id) DO NOTHING",
            nativeQuery = true)
    void register(@Param("id") String id, @Param("sourceService") String sourceService,
                  @Param("sourceType") String sourceType, @Param("initiatedBy") String initiatedBy);

    /**
     * Adds to the counters in the database, so that chunks at the same time do not overwrite each other.
     * A completed ingestion is not changed, because its counters are already in the completion event.
     *
     * @return 1, or 0 if the ingestion is completed
     */
    @Modifying
    @Query("""
            UPDATE ProteinIngestion i
            SET i.createdCount = i.createdCount + :created,
                i.updatedCount = i.updatedCount + :updated,
                i.unchangedCount = i.unchangedCount + :unchanged,
                i.staleCount = i.staleCount + :stale,
                i.rejectedCount = i.rejectedCount + :rejected
            WHERE i.id = :id AND i.status <> 'COMPLETED'
            """)
    int addCounts(@Param("id") String id, @Param("created") int created, @Param("updated") int updated,
                  @Param("unchanged") int unchanged, @Param("stale") int stale, @Param("rejected") int rejected);
}
