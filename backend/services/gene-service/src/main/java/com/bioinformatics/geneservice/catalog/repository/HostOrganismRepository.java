package com.bioinformatics.geneservice.catalog.repository;

import com.bioinformatics.geneservice.catalog.entity.HostOrganism;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

/**
 * Spring Data JPA repository for {@link HostOrganism}.
 */
public interface HostOrganismRepository extends JpaRepository<HostOrganism, Integer> {

    List<HostOrganism> findByProteinId(Long proteinId);

    List<HostOrganism> findByProtein_IdIn(Collection<Long> proteinIds);
}

