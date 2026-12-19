package com.bioinformatics.common.gene.repository;

import com.bioinformatics.common.gene.entity.ProteinPublication;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

/**
 * @deprecated Use {@link com.bioinformatics.geneservice.catalog.repository.ProteinPublicationRepository} instead.
 */
@Deprecated(forRemoval = true)
public interface ProteinPublicationRepository extends JpaRepository<ProteinPublication, Long> {

    List<ProteinPublication> findByProteinId(Long proteinId);

    List<ProteinPublication> findByProtein_IdIn(Collection<Long> proteinIds);
}