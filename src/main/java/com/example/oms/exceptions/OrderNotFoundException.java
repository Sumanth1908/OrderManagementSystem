package com.example.oms.exceptions;

import java.util.UUID;

/**
 * Thrown by {@link com.example.oms.service.OrderService} whenever a lookup by id finds no
 * matching order. Mapped to {@code 404 Not Found} by
 * {@link GlobalExceptionHandler#handleOrderNotFound}.
 */
public class OrderNotFoundException extends RuntimeException {

    private final UUID orderId;

    public OrderNotFoundException(UUID orderId) {
        super("Order not found: " + orderId);
        this.orderId = orderId;
    }

    public UUID getOrderId() {
        return orderId;
    }
}
