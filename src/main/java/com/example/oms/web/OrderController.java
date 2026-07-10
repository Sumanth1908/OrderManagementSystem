package com.example.oms.web;

import com.example.oms.config.CacheConfig;
import com.example.oms.domain.Order;
import com.example.oms.domain.OrderItem;
import com.example.oms.domain.OrderStatus;
import com.example.oms.service.OrderService;
import com.example.oms.web.dto.CreateOrderRequest;
import com.example.oms.web.dto.OrderResponse;
import com.example.oms.web.dto.OrderSummary;
import com.example.oms.web.dto.PageResponse;
import com.example.oms.web.dto.UpdateOrderStatusRequest;
import jakarta.validation.Valid;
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

@RestController
@RequestMapping("/api/v1/orders")
public class OrderController {

    private final OrderService orderService;

    public OrderController(OrderService orderService) {
        this.orderService = orderService;
    }

    @PostMapping
    public ResponseEntity<OrderResponse> createOrder(@Valid @RequestBody CreateOrderRequest request) {
        List<OrderItem> items = request.items().stream()
                .map(i -> OrderItem.of(i.productId(), i.productName(), i.quantity(), i.unitPrice()))
                .toList();
        Order order = orderService.createOrder(request.customerId(), items);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}")
                .buildAndExpand(order.getId())
                .toUri();
        return ResponseEntity.created(location).body(OrderResponse.from(order));
    }

    @GetMapping("/{id}")
    @Cacheable(cacheNames = CacheConfig.ORDERS_CACHE, key = "#id")
    public OrderResponse getOrder(@PathVariable UUID id) {
        return OrderResponse.from(orderService.getOrder(id));
    }

    @GetMapping
    public PageResponse<OrderSummary> listOrders(
            @RequestParam(required = false) OrderStatus status,
            @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {
        return PageResponse.from(orderService.listOrders(status, pageable).map(OrderSummary::from));
    }

    @PutMapping("/{id}/status")
    @CacheEvict(cacheNames = CacheConfig.ORDERS_CACHE, key = "#id")
    public OrderResponse updateStatus(@PathVariable UUID id, @Valid @RequestBody UpdateOrderStatusRequest request) {
        return OrderResponse.from(orderService.updateStatus(id, request.status()));
    }

    @PostMapping("/{id}/cancel")
    @CacheEvict(cacheNames = CacheConfig.ORDERS_CACHE, key = "#id")
    public OrderResponse cancelOrder(@PathVariable UUID id) {
        return OrderResponse.from(orderService.cancelOrder(id));
    }
}
