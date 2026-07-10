package com.example.oms.scheduler;

import com.example.oms.dto.CreateOrderRequest;
import com.example.oms.dto.OrderItemRequest;
import com.example.oms.dto.OrderResponse;
import com.example.oms.events.OutboxEventRepository;
import com.example.oms.repository.OrderRepository;
import com.example.oms.support.AbstractIntegrationTest;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.test.context.TestPropertySource;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.example.oms.config.KafkaConfig.ORDER_EVENTS_TOPIC;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = {
        "order.promotion.enabled=false",
        "order.outbox.enabled=true",
        "order.outbox.interval-ms=200"
})
class OutboxEventPublisherIT extends AbstractIntegrationTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Value("${spring.kafka.bootstrap-servers}")
    private String bootstrapServers;

    private Consumer<String, String> consumer;

    @BeforeEach
    void setUp() {
        orderRepository.deleteAll();
        outboxEventRepository.deleteAll();

        Map<String, Object> consumerProps = Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers,
                ConsumerConfig.GROUP_ID_CONFIG, "outbox-event-publisher-it-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        consumer = new DefaultKafkaConsumerFactory<String, String>(consumerProps).createConsumer();
        consumer.subscribe(List.of(ORDER_EVENTS_TOPIC));
    }

    @AfterEach
    void tearDown() {
        consumer.close();
        orderRepository.deleteAll();
        outboxEventRepository.deleteAll();
    }

    @Test
    void orderCreationPublishesOrderCreatedEventToKafka() {
        CreateOrderRequest request = new CreateOrderRequest(UUID.randomUUID(),
                List.of(new OrderItemRequest(UUID.randomUUID(), "Widget", 2, new BigDecimal("10.00"))));

        ResponseEntity<OrderResponse> createResponse =
                restTemplate.postForEntity("/api/v1/orders", request, OrderResponse.class);
        assertThat(createResponse.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        UUID orderId = createResponse.getBody().id();

        Awaitility.await()
                .atMost(Duration.ofSeconds(10))
                .untilAsserted(() -> {
                    ConsumerRecords<String, String> records = consumer.poll(Duration.ofMillis(500));
                    List<ConsumerRecord<String, String>> matches = new ArrayList<ConsumerRecord<String, String>>();
                    records.records(ORDER_EVENTS_TOPIC).forEach(matches::add);
                    matches.removeIf(r -> !r.key().equals(orderId.toString()));
                    assertThat(matches).isNotEmpty();
                    assertThat(matches.get(0).value()).contains(orderId.toString());
                    assertThat(matches.get(0).value()).contains("\"totalAmount\":20.0");
                });

        Awaitility.await()
                .atMost(Duration.ofSeconds(10))
                .untilAsserted(() -> {
                    boolean anyPublished = outboxEventRepository.findAll().stream()
                            .filter(e -> e.getAggregateId().equals(orderId))
                            .anyMatch(e -> e.getPublishedAt() != null);
                    assertThat(anyPublished).isTrue();
                });
    }
}
