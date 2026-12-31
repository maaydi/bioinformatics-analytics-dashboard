package com.bioinformatics.geneservice.catalog.service;

import com.bioinformatics.common.config.cache.CommonCacheConfig;
import com.bioinformatics.common.config.kafka.KafkaConsumerConfig;
import com.bioinformatics.common.config.kafka.KafkaProducerConfig;
import com.bioinformatics.gene.model.v1.PageResponse;
import com.bioinformatics.geneservice.config.CatalogEventConfig;
import com.bioinformatics.geneservice.config.DashboardCacheConfig;
import com.bioinformatics.geneservice.providers.postgres.gene.service.PostgresGeneService;
import com.bioinformatics.shared.models.kafka.events.ViewRefreshRequestedEvent;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.kafka.annotation.EnableKafka;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.utility.DockerImageName;

import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static com.bioinformatics.shared.models.kafka.KafkaTopics.PROTEIN_EVENTS_IMPORTED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * Sends a real import event to the consumer, with the production cache managers on Redis.
 */
@SpringJUnitConfig(CatalogCacheEvictionConsumerTest.Config.class)
@EmbeddedKafka(partitions = 1, topics = PROTEIN_EVENTS_IMPORTED)
@DirtiesContext
@TestPropertySource(properties = "common.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}")
class CatalogCacheEvictionConsumerTest {

    @Autowired
    KafkaTemplate<String, Object> kafka;
    @Autowired
    CacheManager caches;
    @Autowired
    @Qualifier("redisNonFinalAndRecordCacheManager")
    CacheManager detailCaches;

    @Test
    void importEventClearsTheLocalCatalogCachesOnly() throws Exception {
        var page = new PageResponse<>(List.of(), 0, 10, 0, 0);
        List.of("geneList", "geneSearch", "geneList-kb", "geneSearch-kb").forEach(name -> caches.getCache(name).put("key", page));
        detailCaches.getCache("geneDetail").put("P12345", "old");
        assertThat(caches.getCache("geneList").get("key")).isNotNull();
        assertThat(detailCaches.getCache("geneDetail").get("P12345")).isNotNull();

        kafka.send(PROTEIN_EVENTS_IMPORTED, "job-1",
                new ViewRefreshRequestedEvent("job-1", "test", Instant.now(), "c-1")).get(10, TimeUnit.SECONDS);

        await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> {
            assertThat(caches.getCache("geneList").get("key")).isNull();
            assertThat(caches.getCache("geneSearch").get("key")).isNull();
            assertThat(detailCaches.getCache("geneDetail").get("P12345")).isNull();
        });
        assertThat(caches.getCache("geneList-kb").get("key")).isNotNull();
        assertThat(caches.getCache("geneSearch-kb").get("key")).isNotNull();
    }

    @Test
    void coversEveryCacheOfTheLocalCatalog() {
        var used = Arrays.stream(PostgresGeneService.class.getDeclaredMethods())
                .filter(method -> method.isAnnotationPresent(Cacheable.class))
                .flatMap(method -> Arrays.stream(method.getAnnotation(Cacheable.class).value()))
                .toList();

        assertThat(CatalogCacheEvictor.CACHE_NAMES).containsExactlyInAnyOrderElementsOf(used);
    }

    @TestConfiguration(proxyBeanMethods = false)
    @EnableKafka
    @Import({CatalogCacheEvictionConsumer.class, CatalogCacheEvictor.class, CatalogEventConfig.class,
            DashboardCacheConfig.class})
    @ImportAutoConfiguration({KafkaProducerConfig.class, KafkaConsumerConfig.class, CommonCacheConfig.class})
    static class Config {

        @Bean(initMethod = "start", destroyMethod = "stop")
        GenericContainer<?> redis() {
            return new GenericContainer<>(DockerImageName.parse("redis:7-alpine")).withExposedPorts(6379);
        }

        @Bean
        LettuceConnectionFactory redisConnectionFactory(GenericContainer<?> redis) {
            return new LettuceConnectionFactory(redis.getHost(), redis.getMappedPort(6379));
        }
    }
}
