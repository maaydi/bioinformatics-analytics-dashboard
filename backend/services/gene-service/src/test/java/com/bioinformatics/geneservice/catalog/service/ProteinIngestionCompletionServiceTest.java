package com.bioinformatics.geneservice.catalog.service;

import com.bioinformatics.gene.model.v1.event.CatalogActor;
import com.bioinformatics.geneservice.catalog.entity.ProteinIngestion;
import com.bioinformatics.geneservice.catalog.repository.ProteinIngestionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.InstanceOfAssertFactories.type;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Tests the order of commit and cache eviction. The database behaviour is in
 * {@link ProteinIngestionServiceIntegrationTest}, the endpoint in {@code InternalCatalogApiTest}.
 */
@ExtendWith(MockitoExtension.class)
class ProteinIngestionCompletionServiceTest {

    private static final CatalogActor ADMIN = new CatalogActor("42", "USER", "import-service");

    @Mock
    private ProteinIngestionRepository ingestions;
    @Mock
    private CatalogOutboxWriter outboxWriter;
    @Mock
    private CatalogCacheEvictor cacheEvictor;
    @Mock
    private PlatformTransactionManager transactionManager;

    private ProteinIngestionCompletionService service;

    @BeforeEach
    void setUp() {
        service = new ProteinIngestionCompletionService(ingestions, outboxWriter, cacheEvictor,
                new TransactionTemplate(transactionManager));
        when(ingestions.findByIdForUpdate("ing-1")).thenReturn(Optional.of(
                ProteinIngestion.builder().id("ing-1").sourceType("FILE_DAT").createdCount(3).build()));
    }

    @Test
    void cachesAreClearedAfterTheCommit() {
        service.complete("ing-1", ADMIN);

        var order = inOrder(outboxWriter, transactionManager, cacheEvictor);
        order.verify(outboxWriter).writeIngestionCompleted(any(), any(), any());
        order.verify(transactionManager).commit(any());
        order.verify(cacheEvictor).evictAll();
    }

    @Test
    void cachesAreKeptWhenTheCompletionFails() {
        doThrow(new IllegalStateException("db down")).when(outboxWriter).writeIngestionCompleted(any(), any(), any());

        assertThatThrownBy(() -> service.complete("ing-1", ADMIN)).hasMessage("db down");

        verify(transactionManager).rollback(any());
        verifyNoInteractions(cacheEvictor);
    }

    @Test
    void failedEvictionAsksForARetryThatClearsTheCachesWithoutASecondEvent() {
        doThrow(new DataAccessResourceFailureException("redis down")).doNothing().when(cacheEvictor).evictAll();

        assertThatThrownBy(() -> service.complete("ing-1", ADMIN))
                .asInstanceOf(type(ResponseStatusException.class))
                .extracting(ResponseStatusException::getStatusCode).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        verify(transactionManager).commit(any());

        assertThat(service.complete("ing-1", ADMIN).created()).isEqualTo(3);
        verify(cacheEvictor, times(2)).evictAll();
        verify(outboxWriter, times(1)).writeIngestionCompleted(any(), any(), any());
    }
}
