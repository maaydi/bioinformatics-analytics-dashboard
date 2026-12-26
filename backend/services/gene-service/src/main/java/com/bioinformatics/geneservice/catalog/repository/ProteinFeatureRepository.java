package com.bioinformatics.geneservice.catalog.repository;

import com.bioinformatics.geneservice.catalog.entity.ProteinFeature;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface ProteinFeatureRepository extends JpaRepository<ProteinFeature, Long> {
    @Query(value = """
            SELECT DISTINCT feature_type FROM protein_feature WHERE LOWER(feature_type) LIKE LOWER(CONCAT('%', :query, '%')) LIMIT 10
            """, nativeQuery = true)
    List<String> findTop10ByFeatureTypeContainingIgnoreCase(@Param("query") String query);

    List<ProteinFeature> findByProteinId(Long proteinId);

    List<ProteinFeature> findByProtein_IdIn(Collection<Long> proteinIds);
}