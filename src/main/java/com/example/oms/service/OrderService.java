package com.example.oms.service;

import com.example.oms.config.CacheConfig;
import com.example.oms.domain.Order;
import com.example.oms.domain.OrderItem;
import com.example.oms.domain.OrderStatus;
import com.example.oms.exceptions.OrderNotFoundException;
import com.example.oms.repository.OrderRepository;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

@Service
public class OrderService {

    private final OrderRepository orderRepository;
    private final Clock clock;

    public OrderService(OrderRepository orderRepository, Clock clock) {
        this.orderRepository = orderRepository;
        this.clock = clock;
    }

    @Transactional
    public Order createOrder(UUID customerId, List<OrderItem> items) {
        Order order = Order.create(customerId, items, clock.instant());
        return orderRepository.save(order);
    }

    @Transactional(readOnly = true)
    public Order getOrder(UUID id) {
        return orderRepository.findWithItemsById(id)
                .orElseThrow(() -> new OrderNotFoundException(id));
    }

    @Transactional(readOnly = true)
    public Page<Order> listOrders(OrderStatus status, Pageable pageable) {
        return status != null
                ? orderRepository.findByStatus(status, pageable)
                : orderRepository.findAll(pageable);
    }

    @Transactional
    public Order updateStatus(UUID id, OrderStatus target) {
        Order order = orderRepository.findWithLockById(id)
                .orElseThrow(() -> new OrderNotFoundException(id));
        order.transitionTo(target, clock.instant());
        return order;
    }

    @Transactional
    public Order cancelOrder(UUID id) {
        Order order = orderRepository.findWithLockById(id)
                .orElseThrow(() -> new OrderNotFoundException(id));
        order.cancel(clock.instant());
        return order;
    }

    @Transactional
    @CacheEvict(cacheNames = CacheConfig.ORDERS_CACHE, allEntries = true)
    public int promotePendingOrders() {
        return orderRepository.promoteAllPendingToProcessing(clock.instant());
    }
}
