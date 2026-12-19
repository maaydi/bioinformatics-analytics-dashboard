package com.bioinformatics.geneservice.catalog.repository;

import com.bioinformatics.geneservice.catalog.entity.ProteinComment;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface ProteinCommentRepository extends JpaRepository<ProteinComment, Long> {

    List<ProteinComment> findByProteinId(Long proteinId);

    List<ProteinComment> findByProtein_IdIn(Collection<Long> proteinIds);

}

