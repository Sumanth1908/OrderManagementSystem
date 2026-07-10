package com.example.oms.controllers;

import com.example.oms.config.CacheConfig;
import com.example.oms.domain.Order;
import com.example.oms.domain.OrderItem;
import com.example.oms.domain.OrderStatus;
import com.example.oms.dto.CreateOrderRequest;
import com.example.oms.dto.OrderResponse;
import com.example.oms.dto.OrderSummary;
import com.example.oms.dto.PageResponse;
import com.example.oms.dto.UpdateOrderStatusRequest;
import com.example.oms.service.OrderService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.Valid;
import lombok.extern.slf4j.Slf4j;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.List;
import java.util.UUID;

/**
 * REST API for order creation, lookup, listing, and status transitions. Maps every domain
 * exception to an RFC 9457 {@code application/problem+json} response via
 * {@link com.example.oms.exceptions.GlobalExceptionHandler} rather than handling errors
 * ad hoc here. {@link #getOrder} is the only Redis-cached endpoint (see
 * {@link com.example.oms.config.CacheConfig}); creation, updates, and cancellation stay
 * fully synchronous even though creation additionally emits an outbox event for downstream
 * Kafka consumers (see {@link com.example.oms.service.OrderService#createOrder}).
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/orders")
public class OrderController {

    private final OrderService orderService;

    public OrderController(OrderService orderService) {
        this.orderService = orderService;
    }

    /**
     * Creates an order. Returns {@code 201} with a {@code Location} header and the created
     * order (server-computed {@code totalAmount}, status {@code PENDING}) immediately —
     * order creation is synchronous even though it also queues an outbox event for Kafka.
     */
    @PostMapping
    public ResponseEntity<OrderResponse> createOrder(@Valid @RequestBody CreateOrderRequest request) {
        List<OrderItem> items = request.items().stream()
                .map(i -> OrderItem.of(i.productId(), i.productName(), i.quantity(), i.unitPrice()))
                .toList();
        Order order = orderService.createOrder(request.customerId(), items);
        log.info("Created order {} for customer {} (total={})", order.getId(), order.getCustomerId(),
                order.getTotalAmount());
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}")
                .buildAndExpand(order.getId())
                .toUri();
        return ResponseEntity.created(location).body(OrderResponse.from(order));
    }

    /**
     * Fetches a single order with its line items. Cached in Redis by id
     * ({@link CacheConfig#ORDERS_CACHE}) — repeated status lookups skip Postgres entirely
     * until a write path evicts this key.
     */
    @GetMapping("/{id}")
    @Cacheable(cacheNames = CacheConfig.ORDERS_CACHE, key = "#id")
    public OrderResponse getOrder(@PathVariable UUID id) {
        log.info("Fetching order {}", id);
        return OrderResponse.from(orderService.getOrder(id));
    }

    /**
     * Lists order summaries (no line items), optionally filtered by status and/or customer id,
     * paginated. Deliberately not cached — see {@code CLAUDE.md} for why list-page caching
     * isn't worth the invalidation complexity here.
     */
    @GetMapping
    @Operation(summary = "List orders",
            description = "Paginated order summaries, optionally filtered by status and/or customer id. "
                    + "Both filters are independent and can be combined.")
    public PageResponse<OrderSummary> listOrders(
            @Parameter(description = "Only return orders in this status.")
            @RequestParam(required = false) OrderStatus status,
            @Parameter(description = "Only return orders belonging to this customer.",
                    example = "11111111-1111-1111-1111-111111111111")
            @RequestParam(required = false) UUID customerId,
            @ParameterObject @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {
        log.info("Getting list of orders for status {} and customerId {}", status, customerId);
        return PageResponse.from(orderService.listOrders(status, customerId, pageable).map(OrderSummary::from));
    }

    /**
     * Moves an order to a new status. Idempotent: re-sending the order's current status is a
     * {@code 200} no-op rather than an error. Any other illegal target (skipping a stage,
     * moving backward, or targeting {@code CANCELLED} directly) returns {@code 409}.
     */
    @PutMapping("/{id}/status")
    @CacheEvict(cacheNames = CacheConfig.ORDERS_CACHE, key = "#id")
    public OrderResponse updateStatus(@PathVariable UUID id, @Valid @RequestBody UpdateOrderStatusRequest request) {
        Order order = orderService.updateStatus(id, request.status());
        log.info("Order {} status updated to {}", order.getId(), order.getStatus());
        return OrderResponse.from(order);
    }

    /**
     * Cancels an order. Only legal while {@code PENDING}; unlike {@link #updateStatus}, this
     * is <b>not</b> idempotent — cancelling an already-cancelled order returns {@code 409}.
     */
    @PostMapping("/{id}/cancel")
    @CacheEvict(cacheNames = CacheConfig.ORDERS_CACHE, key = "#id")
    public OrderResponse cancelOrder(@PathVariable UUID id) {
        Order order = orderService.cancelOrder(id);
        log.info("Order {} cancelled", order.getId());
        return OrderResponse.from(order);
    }
}
