package com.example.oms.domain;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * The order lifecycle state machine. Legal transitions live entirely in
 * {@link #ALLOWED_TRANSITIONS} below — this is the single source of truth for what moves
 * are allowed, consulted by {@link Order#transitionTo} and {@link Order#cancel}. Flow is
 * forward and adjacent-only ({@code PENDING -> PROCESSING -> SHIPPED -> DELIVERED}), with
 * {@code CANCELLED} as a terminal state reachable only from {@code PENDING}.
 */
public enum OrderStatus {
    PENDING,
    PROCESSING,
    SHIPPED,
    DELIVERED,
    CANCELLED;

    private static final Map<OrderStatus, Set<OrderStatus>> ALLOWED_TRANSITIONS = new EnumMap<>(OrderStatus.class);

    static {
        ALLOWED_TRANSITIONS.put(PENDING, EnumSet.of(PROCESSING, CANCELLED));
        ALLOWED_TRANSITIONS.put(PROCESSING, EnumSet.of(SHIPPED));
        ALLOWED_TRANSITIONS.put(SHIPPED, EnumSet.of(DELIVERED));
        ALLOWED_TRANSITIONS.put(DELIVERED, EnumSet.noneOf(OrderStatus.class));
        ALLOWED_TRANSITIONS.put(CANCELLED, EnumSet.noneOf(OrderStatus.class));
    }

    /** Whether moving from this status directly to {@code target} is a legal transition. */
    public boolean canTransitionTo(OrderStatus target) {
        return ALLOWED_TRANSITIONS.get(this).contains(target);
    }

    /** The set of statuses reachable from this one in a single transition. */
    public Set<OrderStatus> allowedNext() {
        return ALLOWED_TRANSITIONS.get(this);
    }

    /** Whether this status has no legal outgoing transitions ({@code DELIVERED}, {@code CANCELLED}). */
    public boolean isTerminal() {
        return ALLOWED_TRANSITIONS.get(this).isEmpty();
    }
}
