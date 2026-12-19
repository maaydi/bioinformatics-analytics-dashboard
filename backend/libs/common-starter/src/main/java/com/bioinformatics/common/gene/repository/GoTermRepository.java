package com.bioinformatics.common.gene.repository;

import com.bioinformatics.common.gene.entity.GoTerm;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Spring Data JPA repository for {@link GoTerm}.
 * @deprecated Use {@link com.bioinformatics.geneservice.catalog.repository.GoTermRepository} instead.
 */
@Deprecated(forRemoval = true)
public interface GoTermRepository
        extends JpaRepository<GoTerm, Integer> {
    Optional<GoTerm> findByGoId(String goId);

    @Query("""
            SELECT go FROM GoTerm go WHERE go.goId IN :goIds
            """)
    List<GoTerm> findAllByGoIdIn(Set<String> goIds);

    @Query(value = """
            SELECT go_id FROM go_term WHERE LOWER(go_id) LIKE LOWER(CONCAT('%', :query, '%')) LIMIT 10
            """, nativeQuery = true)
    List<String> findTop10ByGoIdContainingIgnoreCase(@Param("query") String query);
}