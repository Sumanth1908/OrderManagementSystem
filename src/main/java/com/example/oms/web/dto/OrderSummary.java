package com.example.oms.web.dto;

import com.example.oms.domain.Order;
import com.example.oms.domain.OrderStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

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
