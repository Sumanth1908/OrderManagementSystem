package com.example.oms.domain;

import com.example.oms.exceptions.InvalidStatusTransitionException;
import com.example.oms.exceptions.OrderNotCancellableException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OrderTest {

    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");
    private static final Instant LATER = Instant.parse("2026-01-01T00:05:00Z");

    @Test
    void createComputesTotalFromItems() {
        OrderItem item1 = OrderItem.of(UUID.randomUUID(), "Widget", 2, new BigDecimal("10.00"));
        OrderItem item2 = OrderItem.of(UUID.randomUUID(), "Gadget", 1, new BigDecimal("5.50"));

        Order order = Order.create(UUID.randomUUID(), List.of(item1, item2), NOW);

        assertThat(order.getStatus()).isEqualTo(OrderStatus.PENDING);
        assertThat(order.getTotalAmount()).isEqualByComparingTo("25.50");
        assertThat(order.getCreatedAt()).isEqualTo(NOW);
        assertThat(order.getUpdatedAt()).isEqualTo(NOW);
        assertThat(order.getItems()).hasSize(2);
    }

    @Test
    void createRejectsEmptyItems() {
        assertThatThrownBy(() -> Order.create(UUID.randomUUID(), List.of(), NOW))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void transitionToSameStatusIsNoOp() {
        Order order = newPendingOrder();

        order.transitionTo(OrderStatus.PENDING, LATER);

        assertThat(order.getStatus()).isEqualTo(OrderStatus.PENDING);
        assertThat(order.getUpdatedAt()).isEqualTo(NOW);
    }

    @Test
    void transitionToAllowedTargetUpdatesStatusAndTimestamp() {
        Order order = newPendingOrder();

        order.transitionTo(OrderStatus.PROCESSING, LATER);

        assertThat(order.getStatus()).isEqualTo(OrderStatus.PROCESSING);
        assertThat(order.getUpdatedAt()).isEqualTo(LATER);
    }

    @Test
    void transitionToDisallowedTargetThrows() {
        Order order = newPendingOrder();

        assertThatThrownBy(() -> order.transitionTo(OrderStatus.SHIPPED, LATER))
                .isInstanceOf(InvalidStatusTransitionException.class);
    }

    @Test
    void transitionToDisallowedTargetDoesNotMutateState() {
        Order order = newPendingOrder();

        assertThatThrownBy(() -> order.transitionTo(OrderStatus.DELIVERED, LATER))
                .isInstanceOf(InvalidStatusTransitionException.class);
        assertThat(order.getStatus()).isEqualTo(OrderStatus.PENDING);
        assertThat(order.getUpdatedAt()).isEqualTo(NOW);
    }

    @Test
    void cancelFromPendingSucceeds() {
        Order order = newPendingOrder();

        order.cancel(LATER);

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(order.getUpdatedAt()).isEqualTo(LATER);
    }

    @Test
    void cancelFromNonPendingThrows() {
        Order order = newPendingOrder();
        order.transitionTo(OrderStatus.PROCESSING, LATER);

        assertThatThrownBy(() -> order.cancel(LATER))
                .isInstanceOf(OrderNotCancellableException.class);
    }

    private Order newPendingOrder() {
        OrderItem item = OrderItem.of(UUID.randomUUID(), "Widget", 1, new BigDecimal("9.99"));
        return Order.create(UUID.randomUUID(), List.of(item), NOW);
    }
}
