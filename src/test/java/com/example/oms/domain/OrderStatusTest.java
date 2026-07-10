package com.example.oms.domain;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class OrderStatusTest {

    private record Transition(OrderStatus from, OrderStatus to) {
    }

    private static final List<Transition> ALLOWED = List.of(
            new Transition(OrderStatus.PENDING, OrderStatus.PROCESSING),
            new Transition(OrderStatus.PENDING, OrderStatus.CANCELLED),
            new Transition(OrderStatus.PROCESSING, OrderStatus.SHIPPED),
            new Transition(OrderStatus.SHIPPED, OrderStatus.DELIVERED)
    );

    static Stream<Arguments> allPairs() {
        List<Arguments> args = new ArrayList<>();
        for (OrderStatus from : OrderStatus.values()) {
            for (OrderStatus to : OrderStatus.values()) {
                boolean expected = ALLOWED.stream().anyMatch(t -> t.from() == from && t.to() == to);
                args.add(Arguments.of(from, to, expected));
            }
        }
        return args.stream();
    }

    @ParameterizedTest(name = "{0} -> {1} allowed={2}")
    @MethodSource("allPairs")
    void transitionMatrixCoversEveryPair(OrderStatus from, OrderStatus to, boolean expectedAllowed) {
        assertThat(from.canTransitionTo(to)).isEqualTo(expectedAllowed);
    }

    @Test
    void terminalStatusesHaveNoAllowedNextStates() {
        assertThat(OrderStatus.DELIVERED.isTerminal()).isTrue();
        assertThat(OrderStatus.CANCELLED.isTerminal()).isTrue();
    }

    @Test
    void nonTerminalStatusesHaveAllowedNextStates() {
        assertThat(OrderStatus.PENDING.isTerminal()).isFalse();
        assertThat(OrderStatus.PROCESSING.isTerminal()).isFalse();
        assertThat(OrderStatus.SHIPPED.isTerminal()).isFalse();
    }

    @Test
    void pendingAllowsProcessingAndCancelledOnly() {
        assertThat(OrderStatus.PENDING.allowedNext())
                .containsExactlyInAnyOrder(OrderStatus.PROCESSING, OrderStatus.CANCELLED);
    }
}
