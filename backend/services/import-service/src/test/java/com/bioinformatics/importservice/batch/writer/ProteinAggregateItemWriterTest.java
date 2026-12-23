package com.bioinformatics.importservice.batch.writer;

import com.bioinformatics.common.gene.entity.CrossReference;
import com.bioinformatics.common.gene.entity.ProteinComment;
import com.bioinformatics.common.gene.entity.ProteinEntry;
import com.bioinformatics.common.gene.entity.ProteinFeature;
import com.bioinformatics.common.gene.entity.ProteinPublication;
import com.bioinformatics.common.gene.repository.CrossReferenceRepository;
import com.bioinformatics.common.gene.repository.ProteinCommentRepository;
import com.bioinformatics.common.gene.repository.ProteinEntryRepository;
import com.bioinformatics.common.gene.repository.ProteinPublicationRepository;
import com.bioinformatics.importservice.writer.ProteinAggregateItemWriter;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.batch.infrastructure.item.Chunk;
import org.springframework.transaction.PlatformTransactionManager;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.anyIterable;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ProteinAggregateItemWriterTest {

    @Mock
    private ProteinEntryRepository proteinEntryRepository;
    @Mock
    private CrossReferenceRepository crossReferenceRepository;
    @Mock
    private ProteinCommentRepository proteinCommentRepository;
    @Mock
    private ProteinPublicationRepository proteinPublicationRepository;
    @Mock
    private EntityManager entityManager;
    @Mock
    private PlatformTransactionManager transactionManager;

    @InjectMocks
    private ProteinAggregateItemWriter writer;

    @Test
    void shouldSaveProteinAndChildren() throws Exception {
        // Arrange
        ProteinEntry entry1 = new ProteinEntry();
        entry1.setAccession("P12345");

        CrossReference ref1 = new CrossReference();
        entry1.getCrossReferences().add(ref1);

        ProteinComment comment1 = new ProteinComment();
        entry1.getComments().add(comment1);

        ProteinPublication pub1 = new ProteinPublication();
        entry1.getPublications().add(pub1);

        Chunk<ProteinEntry> chunk = new Chunk<>(List.of(entry1));

        // Act
        writer.write(chunk);

        // Assert
        verify(proteinEntryRepository).saveAll(chunk.getItems());
        verify(crossReferenceRepository).saveAll(anyIterable());
        verify(proteinCommentRepository).saveAll(anyIterable());
        verify(proteinPublicationRepository).saveAll(anyIterable());
        verify(entityManager, times(2)).flush();
        verify(entityManager).clear();
    }

    @Test
    void shouldPersistAsNewWhenAnEarlierAttemptAssignedIds() throws Exception {
        // A rolled-back attempt leaves IDs on the entry and its children; they must not be merged as existing rows.
        var entry = new ProteinEntry();
        entry.setId(7L);
        var feature = new ProteinFeature();
        feature.setId(8L);
        entry.getFeatures().add(feature);
        var reference = new CrossReference();
        reference.setId(9L);
        entry.getCrossReferences().add(reference);

        writer.write(new Chunk<>(List.of(entry)));

        assertNull(entry.getId());
        assertNull(feature.getId());
        assertNull(reference.getId());
        verify(proteinEntryRepository).saveAll(List.of(entry));
    }

    @Test
    void shouldHandleEmptyChildren() throws Exception {
        // Arrange
        ProteinEntry entry1 = new ProteinEntry();
        entry1.setAccession("P12345");

        Chunk<ProteinEntry> chunk = new Chunk<>(List.of(entry1));

        // Act
        writer.write(chunk);

        // Assert
        verify(proteinEntryRepository).saveAll(chunk.getItems());
        verify(crossReferenceRepository, never()).saveAll(anyIterable());
        verify(proteinCommentRepository, never()).saveAll(anyIterable());
        verify(proteinPublicationRepository, never()).saveAll(anyIterable());
        verify(entityManager, times(2)).flush();
        verify(entityManager).clear();
    }
}

