package com.example.oms.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.UUID;

/** Request body for {@code POST /orders}. Server computes {@code totalAmount} itself — never trusts a client-supplied total. */
public record CreateOrderRequest(
        @NotNull UUID customerId,
        @NotEmpty @Size(max = 100) @Valid List<OrderItemRequest> items
) {
}
