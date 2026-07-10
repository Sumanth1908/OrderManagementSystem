package com.example.oms.config;

/**
 * Holds the Kafka topic name shared by the producer
 * ({@link com.example.oms.scheduler.OutboxEventPublisher}) and tests. Not a
 * {@code @Configuration} class — Spring Boot autoconfigures the {@code KafkaTemplate} bean
 * entirely from {@code spring.kafka.*} properties, so there's no bean to declare here, only
 * a constant to share.
 */
public final class KafkaConfig {

    /** Topic that {@code OrderCreated} outbox events are published to. */
    public static final String ORDER_EVENTS_TOPIC = "order-events";

    private KafkaConfig() {
    }
}
