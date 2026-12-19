package com.bioinformatics.geneservice.catalog.repository;

import com.bioinformatics.geneservice.catalog.entity.ProteinIngestion;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

/**
 * Spring Data JPA repository for {@link ProteinIngestion}.
 *
 * <p>The ingestion ledger is catalog-owned by gene-service. The ID is the external
 * ingestion identifier (import job ID).
 */
public interface ProteinIngestionRepository extends JpaRepository<ProteinIngestion, String> {

    Optional<ProteinIngestion> findById(String id);

    boolean existsById(String id);
}

