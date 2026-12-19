package com.bioinformatics.common.gene.repository;

import com.bioinformatics.common.gene.entity.ProteinComment;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

/**
 * @deprecated Use {@link com.bioinformatics.geneservice.catalog.repository.ProteinCommentRepository} instead.
 */
@Deprecated(forRemoval = true)
public interface ProteinCommentRepository extends JpaRepository<ProteinComment, Long> {

    List<ProteinComment> findByProteinId(Long proteinId);

    List<ProteinComment> findByProtein_IdIn(Collection<Long> proteinIds);

}