package com.bioinformatics.geneservice.catalog.service;

import com.bioinformatics.common.correlation.CorrelationContext;
import com.bioinformatics.geneservice.catalog.entity.CatalogOutbox;
import com.bioinformatics.geneservice.config.CatalogOutboxProperties;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.KafkaException;
import org.apache.kafka.common.errors.AuthenticationException;
import org.apache.kafka.common.errors.AuthorizationException;
import org.apache.kafka.common.errors.InterruptException;
import org.apache.kafka.common.errors.RetriableException;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.support.ProducerListener;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * Sends outbox rows to Kafka and waits for the broker (ARCH-002 task 4.7).
 *
 * <p>It has its own producer, because the shared one would encode the stored JSON a second time and may wait longer
 * than a batch transaction should stay open. The producer is not a bean: a second {@code KafkaTemplate} bean would
 * switch off the shared one.
 */
@Component
public class CatalogEventPublisher implements DisposableBean {

    private final KafkaTemplate<String, Object> kafka;

    public CatalogEventPublisher(ProducerFactory<String, Object> producerFactory, CatalogOutboxProperties properties) {
        var timeoutMs = Math.toIntExact(properties.relay().sendTimeout().toMillis());
        kafka = new KafkaTemplate<>(producerFactory, Map.of(
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                ProducerConfig.MAX_BLOCK_MS_CONFIG, timeoutMs,
                ProducerConfig.DELIVERY_TIMEOUT_MS_CONFIG, timeoutMs,
                ProducerConfig.REQUEST_TIMEOUT_MS_CONFIG, timeoutMs / 2));
        // The default listener logs each failed message as an error. The relay already logs what matters.
        kafka.setProducerListener(new ProducerListener<>() {
        });
    }

    /**
     * Sends the rows in order and returns when the broker has answered for each of them.
     *
     * <p>When a topic is unavailable, its remaining rows are not tried, because each one would wait for the full
     * timeout. Those rows are missing in the result.
     *
     * @throws InterruptException if the service stops meanwhile; some rows may have been sent
     */
    public List<Delivery> publish(List<CatalogOutbox> events) {
        var sent = new ArrayList<Sent>(events.size());
        var unavailableTopics = new HashSet<String>();
        for (var event : events) {
            if (unavailableTopics.contains(event.getTopic())) {
                continue;
            }
            var error = send(event);
            sent.add(new Sent(event, error));
            if (error.isDone() && isBrokerFailure(error.join())) {
                unavailableTopics.add(event.getTopic());
            }
        }
        kafka.flush();
        return sent.stream().map(item -> new Delivery(item.event(), item.error().join())).toList();
    }

    /**
     * @return the error of this row, or {@code null} once the broker has acknowledged it
     */
    private CompletableFuture<Exception> send(CatalogOutbox event) {
        // The producer interceptor copies the correlation ID of this scope to the message header.
        try (var _ = CorrelationContext.open(event.getCorrelationId())) {
            return kafka.send(event.getTopic(), event.getMessageKey(), event.getPayload())
                    .handle((_, error) -> error == null ? null : kafkaCause(error));
        } catch (InterruptException e) {
            throw e;
        } catch (RuntimeException e) {
            return CompletableFuture.completedFuture(kafkaCause(e));
        }
    }

    /**
     * Unwraps the exceptions that Spring and the future put around the one of the Kafka client.
     */
    private static Exception kafkaCause(Throwable error) {
        for (var cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof KafkaException kafkaException) {
                return kafkaException;
            }
        }
        return error instanceof Exception exception ? exception : new IllegalStateException(error);
    }

    /**
     * Whether the broker, the topic or the access rights are the problem, so that other rows would fail too.
     */
    private static boolean isBrokerFailure(Exception error) {
        return error instanceof RetriableException
                || error instanceof AuthorizationException
                || error instanceof AuthenticationException;
    }

    @Override
    public void destroy() {
        kafka.destroy();
    }

    private record Sent(CatalogOutbox event, CompletableFuture<Exception> error) {
    }

    /**
     * @param error why the row was not published, or {@code null} if the broker acknowledged it
     */
    public record Delivery(CatalogOutbox event, Exception error) {

        public boolean isPublished() {
            return error == null;
        }

        public boolean isBrokerFailure() {
            return CatalogEventPublisher.isBrokerFailure(error);
        }
    }
}
