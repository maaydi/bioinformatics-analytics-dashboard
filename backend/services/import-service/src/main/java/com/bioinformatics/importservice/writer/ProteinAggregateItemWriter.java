package com.bioinformatics.importservice.writer;

import com.bioinformatics.common.gene.entity.CrossReference;
import com.bioinformatics.common.gene.entity.ProteinComment;
import com.bioinformatics.common.gene.entity.ProteinEntry;
import com.bioinformatics.common.gene.entity.ProteinPublication;
import com.bioinformatics.common.gene.repository.CrossReferenceRepository;
import com.bioinformatics.common.gene.repository.ProteinCommentRepository;
import com.bioinformatics.common.gene.repository.ProteinEntryRepository;
import com.bioinformatics.common.gene.repository.ProteinPublicationRepository;
import jakarta.persistence.EntityManager;
import lombok.extern.slf4j.Slf4j;
import org.springframework.batch.infrastructure.item.Chunk;
import org.springframework.batch.infrastructure.item.ItemWriter;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;

/**
 * Batch ItemWriter that persists a {@link ProteinEntry} and its children
 * (cross-references, comments, publications) in the correct order to avoid
 * issues with CascadeType.ALL on large collections.
 *
 * <p>ProteinEntry (with features and hostOrganisms cascaded through JPA) is
 * persisted first. Then cross-references, comments, and publications are saved
 * explicitly via their own repositories so that Hibernate can batch-insert them
 * without holding the entire object graph in memory.
 *
 * <p>Every item is a new protein: accessions already in the catalog are skipped while the file is
 * parsed. After a failed write, Spring Batch rolls the chunk back and writes the same objects again,
 * one by one. Those objects still hold the IDs of the rolled-back attempt, which would make Hibernate
 * merge them as existing rows and fail. The writer therefore clears those IDs first.
 *
 * <p>Every call writes in its own transaction. Spring Batch writes all items of a rolled-back chunk
 * one by one inside a single transaction. In PostgreSQL, one rejected entry aborts that transaction,
 * so without this the entries after it would fail too and the job could not skip the rejected one.
 */
@Slf4j
public class ProteinAggregateItemWriter implements ItemWriter<ProteinEntry> {

    private final ProteinEntryRepository proteinEntryRepository;
    private final CrossReferenceRepository crossReferenceRepository;
    private final ProteinCommentRepository proteinCommentRepository;
    private final ProteinPublicationRepository proteinPublicationRepository;
    private final EntityManager entityManager;
    private final TransactionTemplate newTransaction;

    public ProteinAggregateItemWriter(
            ProteinEntryRepository proteinEntryRepository,
            CrossReferenceRepository crossReferenceRepository,
            ProteinCommentRepository proteinCommentRepository,
            ProteinPublicationRepository proteinPublicationRepository,
            EntityManager entityManager,
            PlatformTransactionManager transactionManager) {
        this.proteinEntryRepository = proteinEntryRepository;
        this.crossReferenceRepository = crossReferenceRepository;
        this.proteinCommentRepository = proteinCommentRepository;
        this.proteinPublicationRepository = proteinPublicationRepository;
        this.entityManager = entityManager;
        this.newTransaction = new TransactionTemplate(transactionManager);
        this.newTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Override
    public void write(Chunk<? extends ProteinEntry> chunk) {
        newTransaction.executeWithoutResult(status -> persist(chunk));
    }

    private void persist(Chunk<? extends ProteinEntry> chunk) {
        var items = chunk.getItems();
        items.forEach(this::forgetIdsOfEarlierAttempt);

        // Collect children before saving parents (ids not yet assigned)
        var allCrossRefs = new ArrayList<CrossReference>();
        var allComments = new ArrayList<ProteinComment>();
        var allPublications = new ArrayList<ProteinPublication>();

        for (ProteinEntry entry : items) {
            allCrossRefs.addAll(entry.getCrossReferences());
            allComments.addAll(entry.getComments());
            allPublications.addAll(entry.getPublications());
        }

        // Persist ProteinEntry (cascades features + hostOrganisms)
        proteinEntryRepository.saveAll(items);
        entityManager.flush();

        // Ensure children have the protein reference set (protein.id is now populated)
        for (ProteinEntry entry : items) {
            entry.getCrossReferences().forEach(c -> c.setProtein(entry));
            entry.getComments().forEach(c -> c.setProtein(entry));
            entry.getPublications().forEach(p -> p.setProtein(entry));
        }

        // Persist children explicitly
        if (!allCrossRefs.isEmpty()) {
            crossReferenceRepository.saveAll(allCrossRefs);
        }
        if (!allComments.isEmpty()) {
            proteinCommentRepository.saveAll(allComments);
        }
        if (!allPublications.isEmpty()) {
            proteinPublicationRepository.saveAll(allPublications);
        }

        entityManager.flush();
        entityManager.clear();

        log.debug("Wrote chunk: {} protein entries, {} cross-refs, {} comments, {} publications",
                items.size(), allCrossRefs.size(), allComments.size(), allPublications.size());
    }

    /**
     * Clears the IDs that a rolled-back attempt assigned to the entry and its children, so that they
     * are persisted as new rows. Keywords and GO terms are shared and saved separately: they keep theirs.
     */
    private void forgetIdsOfEarlierAttempt(ProteinEntry entry) {
        entry.setId(null);
        entry.getFeatures().forEach(f -> f.setId(null));
        entry.getHostOrganisms().forEach(h -> h.setId(null));
        entry.getCrossReferences().forEach(c -> c.setId(null));
        entry.getComments().forEach(c -> c.setId(null));
        entry.getPublications().forEach(p -> p.setId(null));
    }
}
