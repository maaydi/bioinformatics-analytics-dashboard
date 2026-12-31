package com.bioinformatics.geneservice.catalog.service;

import com.bioinformatics.shared.models.kafka.events.ViewRefreshRequestedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Component;

import static com.bioinformatics.shared.models.kafka.KafkaGroupId.GENE_CACHE_EVICTORS;
import static com.bioinformatics.shared.models.kafka.KafkaTopics.PROTEIN_EVENTS_IMPORTED;

/**
 * Clears the caches of the local catalog after an import that wrote to the tables directly. An ingestion through the
 * internal API clears them with its completion call ({@link ProteinIngestionCompletionService}).
 *
 * <p>Clearing twice is harmless, so duplicate events need no check.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class CatalogCacheEvictionConsumer {

    private final CatalogCacheEvictor cacheEvictor;

    @KafkaListener(
            topics = PROTEIN_EVENTS_IMPORTED,
            groupId = GENE_CACHE_EVICTORS,
            containerFactory = "kafkaListenerContainerFactory",
            properties = {
                    "spring.json.value.default.type=com.bioinformatics.shared.models.kafka.events.ViewRefreshRequestedEvent",
                    "spring.json.use.type.headers=false"
            }
    )
    public void consume(@Payload ViewRefreshRequestedEvent event, Acknowledgment ack) {
        cacheEvictor.evictAll();
        ack.acknowledge();
        log.info("[GENE][CACHE] Local catalog caches cleared after import job {}", event.jobId());
    }
}
