package com.example.oms.events;

import com.example.oms.domain.Order;
import com.example.oms.domain.OrderStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Wire payload published to the {@code order-events} Kafka topic when an order is created.
 * Deliberately a distinct type from {@link com.example.oms.dto.OrderResponse} — the Kafka
 * contract and the REST response contract are different concerns that should be free to
 * evolve independently, even though they look similar today.
 */
public record OrderCreatedEvent(
        UUID orderId,
        UUID customerId,
        OrderStatus status,
        BigDecimal totalAmount,
        List<Item> items,
        Instant createdAt) {

    /** A single line item as it appears on the wire; mirrors {@link com.example.oms.domain.OrderItem}'s fields. */
    public record Item(UUID productId, String productName, int quantity, BigDecimal unitPrice) {
    }

    /** Builds the event from a persisted {@link Order}; called once, at outbox-insert time. */
    public static OrderCreatedEvent from(Order order) {
        List<Item> items = order.getItems().stream()
                .map(i -> new Item(i.getProductId(), i.getProductName(), i.getQuantity(), i.getUnitPrice()))
                .toList();
        return new OrderCreatedEvent(order.getId(), order.getCustomerId(), order.getStatus(),
                order.getTotalAmount(), items, order.getCreatedAt());
    }
}
