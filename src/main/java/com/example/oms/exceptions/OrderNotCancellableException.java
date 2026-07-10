package com.example.oms.exceptions;

import com.example.oms.domain.OrderStatus;

import java.util.UUID;

/**
 * Thrown by {@link com.example.oms.domain.Order#cancel} when the order is not currently
 * {@code PENDING} — includes re-cancelling an already-cancelled order, since cancel is not
 * idempotent. Mapped to {@code 409 Conflict} by
 * {@link GlobalExceptionHandler#handleNotCancellable}.
 */
public class OrderNotCancellableException extends RuntimeException {

    private final UUID orderId;
    private final OrderStatus currentStatus;

    public OrderNotCancellableException(UUID orderId, OrderStatus currentStatus) {
        super("Order %s cannot be cancelled while in status %s".formatted(orderId, currentStatus));
        this.orderId = orderId;
        this.currentStatus = currentStatus;
    }

    public UUID getOrderId() {
        return orderId;
    }

    public OrderStatus getCurrentStatus() {
        return currentStatus;
    }
}
