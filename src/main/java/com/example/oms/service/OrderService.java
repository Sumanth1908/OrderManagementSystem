package com.example.oms.service;

import com.example.oms.config.CacheConfig;
import com.example.oms.domain.Order;
import com.example.oms.domain.OrderItem;
import com.example.oms.domain.OrderStatus;
import com.example.oms.events.OrderCreatedEvent;
import com.example.oms.events.OutboxEvent;
import com.example.oms.events.OutboxEventRepository;
import com.example.oms.exceptions.OrderNotFoundException;
import com.example.oms.repository.OrderRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

/**
 * Application service for the order lifecycle. Thin by design: state-machine rules live in
 * {@link Order}/{@link OrderStatus}, this class only orchestrates persistence, locking, and
 * (for creation) the transactional outbox write — it never inspects or branches on status
 * itself.
 */
@Slf4j
@Service
public class OrderService {

    private static final String ORDER_CREATED_EVENT_TYPE = "OrderCreated";

    private final OrderRepository orderRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public OrderService(OrderRepository orderRepository, OutboxEventRepository outboxEventRepository,
                         ObjectMapper objectMapper, Clock clock) {
        this.orderRepository = orderRepository;
        this.outboxEventRepository = outboxEventRepository;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    /**
     * Creates an order and, in the same transaction, writes an {@code OrderCreated} outbox
     * row for {@link com.example.oms.scheduler.OutboxEventPublisher} to publish to Kafka —
     * the order insert and the outbox insert commit or roll back together, so a client
     * response is never returned for an order whose event write silently failed. Fully
     * synchronous: the caller gets the persisted {@link Order} back immediately, nothing
     * about creation is deferred to the async publisher.
     *
     * @throws IllegalStateException if the event payload cannot be serialized (rolls back
     *                                the whole transaction — never save an order with no
     *                                matching outbox event)
     */
    @Transactional
    public Order createOrder(UUID customerId, List<OrderItem> items) {
        Order order = Order.create(customerId, items, clock.instant());
        Order saved = orderRepository.save(order);
        OutboxEvent event = outboxEventRepository.save(OutboxEvent.create(
                saved.getId(), ORDER_CREATED_EVENT_TYPE, serialize(OrderCreatedEvent.from(saved)), clock.instant()));
        log.info("Wrote outbox event {} (type={}) for order {}; awaiting publish", event.getId(),
                event.getEventType(), saved.getId());
        return saved;
    }

    private String serialize(OrderCreatedEvent event) {
        try {
            return objectMapper.writeValueAsString(event);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize OrderCreatedEvent for order " + event.orderId(), e);
        }
    }

    /**
     * Fetches a single order with its items eagerly loaded.
     *
     * @throws OrderNotFoundException if no order exists with the given id
     */
    @Transactional(readOnly = true)
    public Order getOrder(UUID id) {
        return orderRepository.findWithItemsById(id)
                .orElseThrow(() -> new OrderNotFoundException(id));
    }

    /** Paginated order summaries, optionally filtered by status and/or customer id. */
    @Transactional(readOnly = true)
    public Page<Order> listOrders(OrderStatus status, UUID customerId, Pageable pageable) {
        if (status != null && customerId != null) {
            return orderRepository.findByStatusAndCustomerId(status, customerId, pageable);
        }
        if (status != null) {
            return orderRepository.findByStatus(status, pageable);
        }
        if (customerId != null) {
            return orderRepository.findByCustomerId(customerId, pageable);
        }
        return orderRepository.findAll(pageable);
    }

    /**
     * Moves an order to {@code target}, under a pessimistic row lock
     * ({@link OrderRepository#findWithLockById}) so this serializes correctly against both
     * concurrent single-order writes and the scheduler's bulk promotion.
     *
     * @throws OrderNotFoundException             if no order exists with the given id
     * @throws com.example.oms.exceptions.InvalidStatusTransitionException if {@code target}
     *         is not a legal next status (see {@link Order#transitionTo})
     */
    @Transactional
    public Order updateStatus(UUID id, OrderStatus target) {
        Order order = orderRepository.findWithLockById(id)
                .orElseThrow(() -> new OrderNotFoundException(id));
        order.transitionTo(target, clock.instant());
        return order;
    }

    /**
     * Cancels an order under the same pessimistic lock as {@link #updateStatus}.
     *
     * @throws OrderNotFoundException                                     if no order exists with the given id
     * @throws com.example.oms.exceptions.OrderNotCancellableException if the order is not
     *         currently {@code PENDING} (see {@link Order#cancel})
     */
    @Transactional
    public Order cancelOrder(UUID id) {
        Order order = orderRepository.findWithLockById(id)
                .orElseThrow(() -> new OrderNotFoundException(id));
        order.cancel(clock.instant());
        return order;
    }

    /**
     * Bulk-promotes every still-{@code PENDING} order to {@code PROCESSING} via a single
     * guarded {@code UPDATE ... WHERE status = 'PENDING'} — never loads entities, so it
     * can't be protected by a per-row lock; the guard clause is what keeps it safe against a
     * concurrent single-order cancel. Called by
     * {@link com.example.oms.scheduler.PendingOrderPromoter} on a fixed schedule, not from
     * any HTTP endpoint.
     *
     * @return the number of orders promoted in this run
     */
    @Transactional
    @CacheEvict(cacheNames = CacheConfig.ORDERS_CACHE, allEntries = true)
    public int promotePendingOrders() {
        return orderRepository.promoteAllPendingToProcessing(clock.instant());
    }
}
