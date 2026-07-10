package com.example.oms.scheduler;

import com.example.oms.domain.Order;
import com.example.oms.domain.OrderItem;
import com.example.oms.domain.OrderStatus;
import com.example.oms.repository.OrderRepository;
import com.example.oms.support.AbstractIntegrationTest;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@TestPropertySource(properties = {
        "order.promotion.enabled=true",
        "order.promotion.interval-ms=200"
})
class PendingOrderPromoterSchedulingIT extends AbstractIntegrationTest {

    @Autowired
    private OrderRepository orderRepository;

    @AfterEach
    void cleanUp() {
        orderRepository.deleteAll();
    }

    @Test
    void scheduledJobPromotesPendingOrderWithinAFewTicks() {
        Instant now = Instant.now();
        OrderItem item = OrderItem.of(UUID.randomUUID(), "Widget", 1, new BigDecimal("9.99"));
        Order order = Order.create(UUID.randomUUID(), List.of(item), now);
        Order saved = orderRepository.saveAndFlush(order);

        Awaitility.await()
                .atMost(Duration.ofSeconds(5))
                .untilAsserted(() -> {
                    OrderStatus status = orderRepository.findById(saved.getId()).orElseThrow().getStatus();
                    assertThat(status).isEqualTo(OrderStatus.PROCESSING);
                });
    }
}
