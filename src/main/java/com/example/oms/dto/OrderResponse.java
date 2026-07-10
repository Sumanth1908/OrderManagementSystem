package com.example.oms.dto;

import com.example.oms.domain.Order;
import com.example.oms.domain.OrderStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Full order representation with line items, returned by order creation and
 * {@code GET /orders/{id}} (and cached in Redis by that endpoint). Deliberately a distinct
 * type from the JPA {@link Order} entity and from {@link com.example.oms.events.OrderCreatedEvent} —
 * serializing the entity directly would recurse infinitely via {@code OrderItem}'s
 * back-reference to {@code Order}.
 */
public record OrderResponse(
        UUID id,
        UUID customerId,
        OrderStatus status,
        BigDecimal totalAmount,
        List<OrderItemResponse> items,
        Instant createdAt,
        Instant updatedAt
) {
    public static OrderResponse from(Order order) {
        return new OrderResponse(
                order.getId(),
                order.getCustomerId(),
                order.getStatus(),
                order.getTotalAmount(),
                order.getItems().stream().map(OrderItemResponse::from).toList(),
                order.getCreatedAt(),
                order.getUpdatedAt());
    }
}
