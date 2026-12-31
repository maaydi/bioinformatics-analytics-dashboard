package com.bioinformatics.geneservice.catalog.service;

import com.bioinformatics.common.correlation.CorrelationContext;
import com.bioinformatics.gene.model.v1.ProteinEntryUpsert;
import com.bioinformatics.gene.model.v1.event.CatalogActor;
import com.bioinformatics.geneservice.catalog.entity.CatalogOutbox;
import com.bioinformatics.geneservice.catalog.repository.CatalogOutboxRepository;
import com.bioinformatics.geneservice.config.CatalogOutboxProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.MeterRegistry;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cache.CacheManager;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.kafka.test.utils.KafkaTestUtils;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static com.bioinformatics.gene.model.v1.event.CatalogTopics.PROTEIN_ENTRY_CHANGED;
import static com.bioinformatics.gene.model.v1.event.CatalogTopics.PROTEIN_INGESTION_COMPLETED;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests the outbox relay and the cleanup with a real PostgreSQL and a real broker. The schedule is off: each test
 * starts the relay itself.
 *
 * <p>The completion topic does not exist and the broker does not create topics, which gives a real broker failure.
 */
@SpringBootTest(properties = {
        "common.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}",
        "catalog.outbox.relay.batch-size=3",
        "catalog.outbox.relay.max-attempts=2",
        "catalog.outbox.relay.send-timeout=2s",
        "catalog.outbox.relay.initial-backoff=100ms",
        "catalog.outbox.relay.max-backoff=100ms"})
@EmbeddedKafka(partitions = 2, topics = PROTEIN_ENTRY_CHANGED, brokerProperties = "auto.create.topics.enable=false")
@DirtiesContext
class CatalogOutboxRelayIntegrationTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    /** Over the 1 MB that the producer accepts. */
    private static final int TOO_LARGE = 1_100_000;

    @MockitoBean
    private CacheManager cacheManager;

    @Autowired
    private CatalogOutboxRelay relay;
    @Autowired
    private CatalogOutboxCleanup cleanup;
    @Autowired
    private CatalogEventPublisher publisher;
    @Autowired
    private CatalogOutboxProperties properties;
    @Autowired
    private CatalogOutboxRepository outbox;
    @Autowired
    private ProteinIngestionService ingestionService;
    @Autowired
    private PlatformTransactionManager transactionManager;
    @Autowired
    private TransactionTemplate transactions;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private EmbeddedKafkaBroker broker;
    @Autowired
    private CatalogOutboxMonitor monitor;
    @Autowired
    private MeterRegistry meters;

    @BeforeEach
    void emptyOutbox() {
        // The test classes share one database.
        jdbcTemplate.update("DELETE FROM catalog_outbox");
    }

    @Test
    void publishesTheEventOfAnIngestedProtein() throws Exception {
        try (var _ = CorrelationContext.open("relay-test-1")) {
            ingestionService.upsertChunk("ing-relay-1", "FILE_DAT", new CatalogActor("42", "USER", "import-service"),
                    List.of(ProteinEntryUpsert.builder().accession("P40001").entryName("P40001_HUMAN")
                            .organismName("Homo sapiens").taxid(9606).length(100).evidenceLevel((short) 1).build()));
        }

        relay.relayPending();

        var messages = messages("P40001");
        assertThat(messages).hasSize(1);
        var headers = messages.getFirst().headers();
        assertThat(headers.lastHeader("__TypeId__")).isNull();
        assertThat(new String(headers.lastHeader(CorrelationContext.HEADER).value(), StandardCharsets.UTF_8))
                .isEqualTo("relay-test-1");
        var event = JSON.readTree(messages.getFirst().value());
        assertThat(event.isObject()).as("JSON encoded once").isTrue();
        assertThat(event.get("eventType").asText()).isEqualTo("CREATED");
        assertThat(event.get("payload").get("accession").asText()).isEqualTo("P40001");
        assertThat(outbox.findAll()).singleElement()
                .satisfies(row -> assertThat(row.getPublishedAt()).isNotNull());

        relay.relayPending();
        assertThat(messages("P40001")).as("sent once").hasSize(1);
    }

    @Test
    void publishesABacklogLargerThanABatch() {
        var keys = IntStream.range(0, 8).mapToObj(i -> "BACKLOG" + i).toList();
        keys.forEach(key -> save(key, 1));

        relay.relayPending();

        assertThat(outbox.countByPublishedAtIsNull()).isZero();
        assertThat(messages("BACKLOG")).extracting(ConsumerRecord::key).containsExactlyInAnyOrderElementsOf(keys);
    }

    @Test
    void readsABatchFastWhenABulkImportMadeTheStatisticsStale() {
        // The planner still expects an outbox without waiting rows.
        fillOutbox(500, true);
        jdbcTemplate.execute("ANALYZE catalog_outbox");
        fillOutbox(100_000, false);

        var start = Instant.now();
        for (int i = 0; i < 10; i++) {
            var rows = transactions.execute(_ -> outbox.lockNextBatch(Instant.now(), 500));
            assertThat(rows).hasSize(500);
        }

        assertThat(Duration.between(start, Instant.now())).isLessThan(Duration.ofSeconds(3));
    }

    @Test
    void sendsARowAgainWhenTheServiceStoppedBeforeTheCommit() {
        save("CRASH", 1);
        var crashing = new CatalogOutboxRelay(outbox, publisher, new TransactionTemplate(transactionManager) {
            @Override
            public <T> T execute(TransactionCallback<T> action) {
                return super.execute(status -> {
                    var result = action.doInTransaction(status);
                    status.setRollbackOnly();
                    return result;
                });
            }
        }, properties, new CatalogMetrics(meters));
        var published = count(CatalogMetrics.PUBLISHED, "topic", PROTEIN_ENTRY_CHANGED);
        var delays = meters.get(CatalogMetrics.PUBLISH_DELAY).tag("topic", PROTEIN_ENTRY_CHANGED).timers().stream()
                .mapToLong(timer -> timer.count()).sum();

        crashing.relayPending();
        assertThat(outbox.countByPublishedAtIsNull()).isEqualTo(1);
        relay.relayPending();

        assertThat(outbox.countByPublishedAtIsNull()).isZero();
        assertThat(messages("CRASH")).hasSize(2).extracting(ConsumerRecord::value).containsOnly(payload(1, 0));
        assertThat(count(CatalogMetrics.PUBLISHED, "topic", PROTEIN_ENTRY_CHANGED)).as("counted once")
                .isEqualTo(published + 1);
        assertThat(meters.get(CatalogMetrics.PUBLISH_DELAY).tag("topic", PROTEIN_ENTRY_CHANGED).timer().count())
                .isEqualTo(delays + 1);
    }

    @Test
    void anotherInstanceSkipsLockedRowsAndKeepsTheOrderOfAProtein() throws Exception {
        var first = save("LOCK1", 1);
        var second = save("LOCK1", 2);
        var other = save("LOCK2", 1);
        var locked = new CountDownLatch(1);
        var release = new CountDownLatch(1);

        var otherInstance = CompletableFuture.supplyAsync(() -> transactions.execute(_ -> {
            var ids = ids(outbox.lockNextBatch(Instant.now(), 1));
            locked.countDown();
            await(release);
            return ids;
        }));
        try {
            await(locked);
            // Revision 2 is free, but revision 1 is not published yet
            assertThat(nextIds()).containsExactly(other.getId());
        } finally {
            release.countDown();
        }
        assertThat(otherInstance.get(10, TimeUnit.SECONDS)).containsExactly(first.getId());

        relay.relayPending();
        relay.relayPending();

        assertThat(messages("LOCK1")).extracting(ConsumerRecord::value)
                .containsExactly(payload(1, 0), payload(2, 0));
        assertThat(outbox.findById(second.getId()).orElseThrow().getPublishedAt()).isNotNull();
    }

    @Test
    void retriesABadRowThenFlagsItAndPublishesTheNewerState() throws Exception {
        var bad = save(PROTEIN_ENTRY_CHANGED, "POISON", 1, TOO_LARGE);
        var newer = save("POISON", 2);
        var other = save("HEALTHY", 1);
        var retries = count(CatalogMetrics.PUBLISH_FAILURES, "outcome", "retry");
        var poisoned = count(CatalogMetrics.PUBLISH_FAILURES, "outcome", "poison");

        relay.relayPending();

        var retried = outbox.findById(bad.getId()).orElseThrow();
        assertThat(retried.getAttempts()).isEqualTo(1);
        assertThat(retried.getLastError()).contains("RecordTooLargeException");
        assertThat(retried.getNextAttemptAt()).isNotNull();
        assertThat(retried.getFailedAt()).isNull();
        assertThat(outbox.findById(other.getId()).orElseThrow().getPublishedAt()).isNotNull();
        assertThat(outbox.findById(newer.getId()).orElseThrow().getPublishedAt())
                .as("waits for revision 1").isNull();

        Thread.sleep(150);
        relay.relayPending();
        var flagged = outbox.findById(bad.getId()).orElseThrow();
        assertThat(flagged.getAttempts()).isEqualTo(2);
        assertThat(flagged.getFailedAt()).isNotNull();
        assertThat(flagged.getPublishedAt()).isNull();

        relay.relayPending();
        assertThat(messages("POISON")).extracting(ConsumerRecord::value).containsExactly(payload(2, 0));
        assertThat(nextIds()).isEmpty();
        assertThat(count(CatalogMetrics.PUBLISH_FAILURES, "outcome", "retry")).isEqualTo(retries + 1);
        assertThat(count(CatalogMetrics.PUBLISH_FAILURES, "outcome", "poison")).isEqualTo(poisoned + 1);

        monitor.sample();
        assertThat(gauge(CatalogMetrics.POISON)).isEqualTo(1);
        assertThat(gauge(CatalogMetrics.BACKLOG)).isZero();
    }

    @Test
    void anUnavailableTopicKeepsItsRowsAndDoesNotStopTheOtherTopic() {
        var completion1 = save(PROTEIN_INGESTION_COMPLETED, "ING1", 1, 0);
        var completion2 = save(PROTEIN_INGESTION_COMPLETED, "ING2", 1, 0);
        var entry = save("TOPIC", 1);
        var pauses = meters.get(CatalogMetrics.RELAY_PAUSES).counter().count();

        relay.relayPending();

        assertThat(outbox.findById(entry.getId()).orElseThrow().getPublishedAt()).isNotNull();
        assertThat(outbox.findAllById(List.of(completion1.getId(), completion2.getId()))).hasSize(2)
                .allSatisfy(row -> {
                    assertThat(row.getPublishedAt()).isNull();
                    assertThat(row.getFailedAt()).isNull();
                    assertThat(row.getAttempts()).isZero();
                });
        assertThat(meters.get(CatalogMetrics.RELAY_PAUSES).counter().count()).isEqualTo(pauses + 1);
        assertThat(count(CatalogMetrics.PUBLISH_FAILURES, "topic", PROTEIN_INGESTION_COMPLETED)).isZero();
    }

    @Test
    void monitorMeasuresTheRowsWaitingAndTheOldestOfThem() {
        monitor.sample();
        assertThat(gauge(CatalogMetrics.BACKLOG)).isZero();
        assertThat(gauge(CatalogMetrics.OLDEST_AGE)).isZero();
        assertThat(gauge(CatalogMetrics.POISON)).isZero();

        var now = Instant.now();
        var oldest = save("MON1", 1);
        var retrying = save("MON2", 1);
        retrying.setNextAttemptAt(now.plus(Duration.ofHours(1)));
        var published = save("MON3", 1);
        published.setPublishedAt(now);
        var flagged = save("MON4", 1);
        flagged.setFailedAt(now);
        outbox.saveAll(List.of(retrying, published, flagged));
        // The entity does not update occurred_at
        jdbcTemplate.update("UPDATE catalog_outbox SET occurred_at = now() - interval '1 hour' WHERE id = ?",
                oldest.getId());
        jdbcTemplate.update("UPDATE catalog_outbox SET occurred_at = now() - interval '1 day' WHERE id IN (?, ?)",
                published.getId(), flagged.getId());

        monitor.sample();

        assertThat(gauge(CatalogMetrics.BACKLOG)).isEqualTo(2);
        assertThat(gauge(CatalogMetrics.OLDEST_AGE)).as("the published and the flagged row do not count")
                .isBetween(3590.0, 3660.0);
        assertThat(gauge(CatalogMetrics.POISON)).isEqualTo(1);
    }

    @Test
    void cleanupDeletesOnlyRowsPublishedBeforeTheRetentionTime() {
        var now = Instant.now();
        var expired = save("OLD", 1);
        expired.setPublishedAt(now.minus(Duration.ofDays(8)));
        var recent = save("RECENT", 1);
        recent.setPublishedAt(now.minus(Duration.ofDays(6)));
        var waiting = save("WAITING", 1);
        waiting.setOccurredAt(now.minus(Duration.ofDays(30)));
        var flagged = save("FLAGGED", 1);
        flagged.setFailedAt(now.minus(Duration.ofDays(30)));
        outbox.saveAll(List.of(expired, recent, waiting, flagged));

        assertThat(cleanup.deleteExpired()).isEqualTo(1);

        assertThat(ids(outbox.findAll()))
                .containsExactlyInAnyOrder(recent.getId(), waiting.getId(), flagged.getId());
    }

    @Test
    void cleanupNeedsSeveralBatchesForALargeBacklog() {
        fillOutbox(CatalogOutboxCleanup.DELETE_BATCH_SIZE + 1, true);

        assertThat(cleanup.deleteExpired()).isEqualTo(CatalogOutboxCleanup.DELETE_BATCH_SIZE + 1);
        assertThat(outbox.count()).isZero();
    }

    private double count(String name, String tag, String value) {
        return meters.find(name).tag(tag, value).counters().stream().mapToDouble(counter -> counter.count()).sum();
    }

    private double gauge(String name) {
        return meters.get(name).gauge().value();
    }

    private CatalogOutbox save(String key, long revision) {
        return save(PROTEIN_ENTRY_CHANGED, key, revision, 0);
    }

    private CatalogOutbox save(String topic, String key, long revision, int padding) {
        return outbox.save(CatalogOutbox.builder()
                .aggregateType("PROTEIN_ENTRY").aggregateId(key).aggregateVersion(revision)
                .eventType("UPDATED").topic(topic).messageKey(key)
                .payload(payload(revision, padding)).correlationId("relay-test").build());
    }

    /**
     * @param published whether the rows were published, 8 days ago
     */
    private void fillOutbox(int rows, boolean published) {
        jdbcTemplate.update("""
                INSERT INTO catalog_outbox
                    (aggregate_type, aggregate_id, event_type, topic, message_key, payload, occurred_at, published_at)
                SELECT 'PROTEIN_ENTRY', 'F' || i, 'CREATED', 'topic', 'F' || i,
                       jsonb_build_object('text', repeat(md5(i::text), 30)),
                       now() - interval '9 days', CASE WHEN ? THEN now() - interval '8 days' END
                FROM generate_series(1, ?) i
                """, published, rows);
    }

    /**
     * In the format in which PostgreSQL returns {@code jsonb}.
     */
    private static String payload(long revision, int padding) {
        return "{\"padding\": \"" + "x".repeat(padding) + "\", \"revision\": " + revision + "}";
    }

    private List<Long> nextIds() {
        return transactions.execute(_ -> ids(outbox.lockNextBatch(Instant.now(), 10)));
    }

    private static List<Long> ids(List<CatalogOutbox> rows) {
        return rows.stream().map(CatalogOutbox::getId).toList();
    }

    private static void await(CountDownLatch latch) {
        try {
            assertThat(latch.await(10, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Reads the whole topic and returns the messages whose key starts with the prefix.
     */
    private List<ConsumerRecord<String, String>> messages(String keyPrefix) {
        var config = KafkaTestUtils.consumerProps(broker, UUID.randomUUID().toString(), false);
        var found = new ArrayList<ConsumerRecord<String, String>>();
        try (var consumer = new KafkaConsumer<>(config, new StringDeserializer(), new StringDeserializer())) {
            var partitions = consumer.partitionsFor(PROTEIN_ENTRY_CHANGED).stream()
                    .map(info -> new TopicPartition(info.topic(), info.partition())).toList();
            consumer.assign(partitions);
            consumer.seekToBeginning(partitions);
            var ends = consumer.endOffsets(partitions);
            while (partitions.stream().anyMatch(partition -> consumer.position(partition) < ends.get(partition))) {
                consumer.poll(Duration.ofMillis(100)).forEach(message -> {
                    if (message.key().startsWith(keyPrefix)) {
                        found.add(message);
                    }
                });
            }
        }
        return found;
    }
}
