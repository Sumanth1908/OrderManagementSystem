package com.example.oms.domain;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OrderItemTest {

    @Test
    void lineTotalMultipliesQuantityAndUnitPrice() {
        OrderItem item = OrderItem.of(UUID.randomUUID(), "Widget", 3, new BigDecimal("2.50"));

        assertThat(item.lineTotal()).isEqualByComparingTo("7.50");
    }

    @Test
    void rejectsNonPositiveQuantity() {
        assertThatThrownBy(() -> OrderItem.of(UUID.randomUUID(), "Widget", 0, new BigDecimal("1.00")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsNonPositiveUnitPrice() {
        assertThatThrownBy(() -> OrderItem.of(UUID.randomUUID(), "Widget", 1, BigDecimal.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
