package com.example.oms.dto;

import com.example.oms.domain.OrderStatus;
import jakarta.validation.constraints.NotNull;

/** Request body for {@code PUT /orders/{id}/status}. Re-sending the order's current status is a no-op, not an error. */
public record UpdateOrderStatusRequest(@NotNull OrderStatus status) {
}
