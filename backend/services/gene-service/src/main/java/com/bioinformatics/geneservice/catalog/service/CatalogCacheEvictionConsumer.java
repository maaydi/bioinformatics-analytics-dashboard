package com.bioinformatics.geneservice.catalog.service;

import com.bioinformatics.shared.models.kafka.events.ViewRefreshRequestedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

import static com.bioinformatics.shared.models.kafka.KafkaGroupId.GENE_CACHE_EVICTORS;
import static com.bioinformatics.shared.models.kafka.KafkaTopics.PROTEIN_EVENTS_IMPORTED;

/**
 * Clears the cached list, search, and detail results of the local catalog after an import.
 *
 * <p>The {@code *-kb} caches hold UniProt results, which an import does not change. Clearing twice is harmless,
 * so duplicate events need no check.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class CatalogCacheEvictionConsumer {

    static final List<String> CACHE_NAMES = List.of("geneList", "geneSearch", "geneDetail");

    // Both Redis managers use the same keys, so the primary one also clears geneDetail.
    private final CacheManager cacheManager;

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
        CACHE_NAMES.forEach(name -> Optional.ofNullable(cacheManager.getCache(name)).ifPresent(Cache::invalidate));
        ack.acknowledge();
        log.info("[GENE][CACHE] Local catalog caches cleared after import job {}", event.jobId());
    }
}
