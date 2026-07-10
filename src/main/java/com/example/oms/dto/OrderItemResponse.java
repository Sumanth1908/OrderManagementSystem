package com.example.oms.dto;

import com.example.oms.domain.OrderItem;

import java.math.BigDecimal;
import java.util.UUID;

/** A single line item as returned by {@code GET /orders/{id}}, including the server-computed {@code lineTotal}. */
public record OrderItemResponse(
        UUID id,
        UUID productId,
        String productName,
        int quantity,
        BigDecimal unitPrice,
        BigDecimal lineTotal
) {
    public static OrderItemResponse from(OrderItem item) {
        return new OrderItemResponse(
                item.getId(),
                item.getProductId(),
                item.getProductName(),
                item.getQuantity(),
                item.getUnitPrice(),
                item.lineTotal());
    }
}
