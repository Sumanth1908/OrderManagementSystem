package com.example.oms.dto;

import com.example.oms.domain.Order;
import com.example.oms.domain.OrderStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Item-free order summary for {@code GET /orders} list pages — avoids N+1s and in-memory pagination over line items. */
public record OrderSummary(
        UUID id,
        UUID customerId,
        OrderStatus status,
        BigDecimal totalAmount,
        Instant createdAt
) {
    public static OrderSummary from(Order order) {
        return new OrderSummary(
                order.getId(),
                order.getCustomerId(),
                order.getStatus(),
                order.getTotalAmount(),
                order.getCreatedAt());
    }
}
