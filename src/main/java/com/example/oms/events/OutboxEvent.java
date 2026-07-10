package com.example.oms.events;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * A row in the transactional outbox. Written in the same DB transaction as the domain change
 * it describes (e.g. {@link com.example.oms.service.OrderService#createOrder}), so the two
 * commit or roll back atomically — this is what avoids the dual-write problem of publishing
 * to Kafka directly after a commit. {@code payload} is the pre-serialized JSON to publish
 * unchanged; {@code publishedAt} is null until
 * {@link com.example.oms.scheduler.OutboxEventPublisher} successfully sends it.
 */
@Entity
@Table(name = "outbox_events")
public class OutboxEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "aggregate_id", nullable = false, updatable = false)
    private UUID aggregateId;

    @Column(name = "event_type", nullable = false, updatable = false, length = 100)
    private String eventType;

    @Column(nullable = false, updatable = false)
    private String payload;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "published_at")
    private Instant publishedAt;

    protected OutboxEvent() {
        // for JPA
    }

    private OutboxEvent(UUID aggregateId, String eventType, String payload, Instant now) {
        this.aggregateId = aggregateId;
        this.eventType = eventType;
        this.payload = payload;
        this.createdAt = now;
    }

    /** @param aggregateId the id of the entity this event describes (e.g. an order id) */
    public static OutboxEvent create(UUID aggregateId, String eventType, String payload, Instant now) {
        return new OutboxEvent(aggregateId, eventType, payload, now);
    }

    /** Marks this row published; called by the publisher only after a successful Kafka send. */
    public void markPublished(Instant now) {
        this.publishedAt = now;
    }

    public UUID getId() {
        return id;
    }

    public UUID getAggregateId() {
        return aggregateId;
    }

    public String getEventType() {
        return eventType;
    }

    public String getPayload() {
        return payload;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getPublishedAt() {
        return publishedAt;
    }
}
