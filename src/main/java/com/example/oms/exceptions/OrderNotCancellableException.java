package com.example.oms.exceptions;

import com.example.oms.domain.OrderStatus;

import java.util.UUID;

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
