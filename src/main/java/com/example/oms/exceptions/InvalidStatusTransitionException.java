package com.example.oms.exceptions;

import com.example.oms.domain.OrderStatus;

import java.util.UUID;

public class InvalidStatusTransitionException extends RuntimeException {

    private final UUID orderId;
    private final OrderStatus currentStatus;
    private final OrderStatus requestedStatus;

    public InvalidStatusTransitionException(UUID orderId, OrderStatus currentStatus, OrderStatus requestedStatus) {
        super("Cannot transition order %s from %s to %s".formatted(orderId, currentStatus, requestedStatus));
        this.orderId = orderId;
        this.currentStatus = currentStatus;
        this.requestedStatus = requestedStatus;
    }

    public UUID getOrderId() {
        return orderId;
    }

    public OrderStatus getCurrentStatus() {
        return currentStatus;
    }

    public OrderStatus getRequestedStatus() {
        return requestedStatus;
    }
}
