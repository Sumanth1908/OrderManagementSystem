package com.example.oms.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.util.UUID;

/** A single line item within {@link CreateOrderRequest}. Client-supplied price is trusted for input, not for the order total. */
public record OrderItemRequest(
        @NotNull UUID productId,
        @NotBlank String productName,
        @NotNull @Min(1) @Max(1000) Integer quantity,
        @NotNull @DecimalMin("0.01") @Digits(integer = 10, fraction = 2) BigDecimal unitPrice
) {
}
