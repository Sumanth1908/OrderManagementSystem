package com.example.oms.scheduler;

import com.example.oms.events.OutboxEvent;
import com.example.oms.events.OutboxEventRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.Limit;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static com.example.oms.config.KafkaConfig.ORDER_EVENTS_TOPIC;

/**
 * Drains the transactional outbox to Kafka. Polls {@code outbox_events} for unpublished rows
 * on a fixed schedule (default every 5s), publishes each to
 * {@link com.example.oms.config.KafkaConfig#ORDER_EVENTS_TOPIC}, and marks it published on a
 * successful send. Failures are logged and left for the next tick — one bad event never
 * blocks the rest of the batch, and an uncaught exception is never allowed to escape
 * {@link #publishOutboxEvents} and kill future scheduled runs. This gives Kafka
 * <b>at-least-once</b> delivery: a crash between a successful send and the
 * {@code published_at} update can redeliver an event, which consumers must tolerate. Disable
 * via {@code order.outbox.enabled}.
 */
@Slf4j
@Component
@ConditionalOnProperty(value = "order.outbox.enabled", havingValue = "true", matchIfMissing = true)
public class OutboxEventPublisher {

    private static final Duration SEND_TIMEOUT = Duration.ofSeconds(10);

    private final OutboxEventRepository outboxEventRepository;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final Clock clock;
    private final int batchSize;

    public OutboxEventPublisher(OutboxEventRepository outboxEventRepository,
                                 KafkaTemplate<String, String> kafkaTemplate,
                                 Clock clock,
                                 @Value("${order.outbox.batch-size:100}") int batchSize) {
        this.outboxEventRepository = outboxEventRepository;
        this.kafkaTemplate = kafkaTemplate;
        this.clock = clock;
        this.batchSize = batchSize;
    }

    /** One poll tick: fetch up to {@code order.outbox.batch-size} unpublished rows, publish each, mark it published. */
    @Scheduled(fixedDelayString = "${order.outbox.interval-ms:5000}")
    public void publishOutboxEvents() {
        List<OutboxEvent> pending = outboxEventRepository
                .findByPublishedAtIsNullOrderByCreatedAtAsc(Limit.of(batchSize));

        int published = 0;
        for (OutboxEvent event : pending) {
            try {
                kafkaTemplate.send(ORDER_EVENTS_TOPIC, event.getAggregateId().toString(), event.getPayload())
                        .get(SEND_TIMEOUT.toSeconds(), TimeUnit.SECONDS);
                event.markPublished(clock.instant());
                outboxEventRepository.save(event);
                published++;
            } catch (Exception e) {
                log.warn("Failed to publish outbox event {} (aggregateId={}, type={}); will retry next tick",
                        event.getId(), event.getAggregateId(), event.getEventType(), e);
            }
        }
        log.info("Published {} of {} pending outbox event(s)", published, pending.size());
    }
}
