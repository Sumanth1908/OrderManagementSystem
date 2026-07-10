package com.example.oms.domain;

import com.example.oms.exceptions.InvalidStatusTransitionException;
import com.example.oms.exceptions.OrderNotCancellableException;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import lombok.Getter;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/**
 * The order aggregate root. Owns its line items and its own status lifecycle
 * ({@code PENDING -> PROCESSING -> SHIPPED -> DELIVERED}, with {@code CANCELLED} reachable
 * only from {@code PENDING}). All status mutation goes through {@link #transitionTo} or
 * {@link #cancel} so illegal transitions can never bypass the {@link OrderStatus} state
 * machine, regardless of which caller (controller, scheduler) is driving the change.
 */
@Entity
@Table(name = "orders")
public class Order {

    @Getter
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Getter
    @Column(name = "customer_id", nullable = false, updatable = false)
    private UUID customerId;

    @Getter
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private OrderStatus status;

    @Getter
    @Column(name = "total_amount", nullable = false, precision = 12, scale = 2)
    private BigDecimal totalAmount;

    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<OrderItem> items = new ArrayList<>();

    @Getter
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Getter
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Order() {
        // for JPA
    }

    private Order(UUID customerId, List<OrderItem> items, Instant now) {
        if (items == null || items.isEmpty()) {
            throw new IllegalArgumentException("An order must contain at least one item");
        }
        this.customerId = customerId;
        this.status = OrderStatus.PENDING;
        this.items = new ArrayList<>();
        items.forEach(this::addItem);
        this.totalAmount = computeTotal();
        this.createdAt = now;
        this.updatedAt = now;
    }

    /**
     * Creates a new order in {@link OrderStatus#PENDING}, computing {@code totalAmount} from
     * the given items server-side (never trusts a client-supplied total).
     *
     * @param customerId the owning customer
     * @param items      the line items; must be non-null and non-empty
     * @param now        creation timestamp, from the injected {@link java.time.Clock}
     * @throws IllegalArgumentException if {@code items} is null or empty
     */
    public static Order create(UUID customerId, List<OrderItem> items, Instant now) {
        return new Order(customerId, items, now);
    }

    private void addItem(OrderItem item) {
        item.assignTo(this);
        items.add(item);
    }

    private BigDecimal computeTotal() {
        return items.stream()
                .map(OrderItem::lineTotal)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /**
     * Moves the order to {@code target}, enforcing {@link OrderStatus#canTransitionTo}.
     * Idempotent per PUT semantics: requesting the current status again is a no-op, not an error.
     *
     * @throws InvalidStatusTransitionException if {@code target} is not a legal next status
     */
    public void transitionTo(OrderStatus target, Instant now) {
        if (status == target) {
            return;
        }
        if (!status.canTransitionTo(target)) {
            throw new InvalidStatusTransitionException(id, status, target);
        }
        status = target;
        updatedAt = now;
    }

    /**
     * Cancels the order. Only legal from {@link OrderStatus#PENDING}; unlike
     * {@link #transitionTo}, this is <b>not</b> idempotent — cancelling an already-cancelled
     * (or otherwise non-pending) order throws rather than silently succeeding.
     *
     * @throws OrderNotCancellableException if the order is not currently {@code PENDING}
     */
    public void cancel(Instant now) {
        if (status != OrderStatus.PENDING) {
            throw new OrderNotCancellableException(id, status);
        }
        status = OrderStatus.CANCELLED;
        updatedAt = now;
    }

    public List<OrderItem> getItems() {
        return Collections.unmodifiableList(items);
    }

}
