package com.example.oms.repository;

import com.example.oms.domain.Order;
import com.example.oms.domain.OrderItem;
import com.example.oms.domain.OrderStatus;
import com.example.oms.support.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class OrderRepositoryIT extends AbstractIntegrationTest {

    @Autowired
    private OrderRepository orderRepository;

    private Order persistOrder(OrderStatus status, Instant now) {
        return persistOrder(UUID.randomUUID(), status, now);
    }

    private Order persistOrder(UUID customerId, OrderStatus status, Instant now) {
        OrderItem item = OrderItem.of(UUID.randomUUID(), "Widget", 1, new BigDecimal("9.99"));
        Order order = Order.create(customerId, List.of(item), now);
        if (status != OrderStatus.PENDING) {
            order.transitionTo(status, now);
        }
        return orderRepository.saveAndFlush(order);
    }

    @Test
    void promoteAllPendingToProcessingTouchesOnlyPendingRows() {
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        Order pending1 = persistOrder(OrderStatus.PENDING, now);
        Order pending2 = persistOrder(OrderStatus.PENDING, now);
        Order processing = persistOrder(OrderStatus.PROCESSING, now);
        Order shipped = persistOrder(OrderStatus.SHIPPED, now);
        Order delivered = persistOrder(OrderStatus.DELIVERED, now);

        Instant later = now.plusSeconds(60);
        int affected = orderRepository.promoteAllPendingToProcessing(later);

        assertThat(affected).isEqualTo(2);
        assertThat(orderRepository.findById(pending1.getId()).orElseThrow().getStatus())
                .isEqualTo(OrderStatus.PROCESSING);
        assertThat(orderRepository.findById(pending2.getId()).orElseThrow().getStatus())
                .isEqualTo(OrderStatus.PROCESSING);
        assertThat(orderRepository.findById(processing.getId()).orElseThrow().getStatus())
                .isEqualTo(OrderStatus.PROCESSING);
        assertThat(orderRepository.findById(shipped.getId()).orElseThrow().getStatus())
                .isEqualTo(OrderStatus.SHIPPED);
        assertThat(orderRepository.findById(delivered.getId()).orElseThrow().getStatus())
                .isEqualTo(OrderStatus.DELIVERED);
    }

    @Test
    void findWithItemsByIdFetchesItems() {
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        Order order = persistOrder(OrderStatus.PENDING, now);

        Order found = orderRepository.findWithItemsById(order.getId()).orElseThrow();

        assertThat(found.getItems()).hasSize(1);
    }

    @Test
    void findByStatusFiltersCorrectly() {
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        persistOrder(OrderStatus.PENDING, now);
        persistOrder(OrderStatus.PROCESSING, now);

        Page<Order> page = orderRepository.findByStatus(OrderStatus.PENDING, PageRequest.of(0, 20));

        assertThat(page.getTotalElements()).isEqualTo(1);
        assertThat(page.getContent().get(0).getStatus()).isEqualTo(OrderStatus.PENDING);
    }

    @Test
    void findByCustomerIdFiltersCorrectly() {
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        UUID customerId = UUID.randomUUID();
        Order forCustomer = persistOrder(customerId, OrderStatus.PENDING, now);
        persistOrder(UUID.randomUUID(), OrderStatus.PENDING, now);

        Page<Order> page = orderRepository.findByCustomerId(customerId, PageRequest.of(0, 20));

        assertThat(page.getTotalElements()).isEqualTo(1);
        assertThat(page.getContent().get(0).getId()).isEqualTo(forCustomer.getId());
    }

    @Test
    void findByStatusAndCustomerIdFiltersCorrectly() {
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        UUID customerId = UUID.randomUUID();
        Order matching = persistOrder(customerId, OrderStatus.PENDING, now);
        persistOrder(customerId, OrderStatus.PROCESSING, now);
        persistOrder(UUID.randomUUID(), OrderStatus.PENDING, now);

        Page<Order> page = orderRepository.findByStatusAndCustomerId(
                OrderStatus.PENDING, customerId, PageRequest.of(0, 20));

        assertThat(page.getTotalElements()).isEqualTo(1);
        assertThat(page.getContent().get(0).getId()).isEqualTo(matching.getId());
    }
}
