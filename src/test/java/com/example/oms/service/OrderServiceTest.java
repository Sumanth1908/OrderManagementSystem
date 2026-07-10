package com.example.oms.service;

import com.example.oms.domain.Order;
import com.example.oms.domain.OrderItem;
import com.example.oms.domain.OrderStatus;
import com.example.oms.events.OutboxEvent;
import com.example.oms.events.OutboxEventRepository;
import com.example.oms.exceptions.OrderNotFoundException;
import com.example.oms.repository.OrderRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OrderServiceTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-01-01T00:00:00Z");

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private OutboxEventRepository outboxEventRepository;

    private OrderService orderService;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);
        ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
        orderService = new OrderService(orderRepository, outboxEventRepository, objectMapper, clock);
    }

    @Test
    void createOrderSetsPendingAndComputesTotal() {
        UUID customerId = UUID.randomUUID();
        List<OrderItem> items = List.of(OrderItem.of(UUID.randomUUID(), "Widget", 2, new BigDecimal("10.00")));
        when(orderRepository.save(any(Order.class))).thenAnswer(inv -> inv.getArgument(0));
        when(outboxEventRepository.save(any(OutboxEvent.class))).thenAnswer(inv -> inv.getArgument(0));

        Order result = orderService.createOrder(customerId, items);

        assertThat(result.getStatus()).isEqualTo(OrderStatus.PENDING);
        assertThat(result.getTotalAmount()).isEqualByComparingTo("20.00");
        assertThat(result.getCreatedAt()).isEqualTo(FIXED_NOW);
        verify(orderRepository).save(any(Order.class));
    }

    @Test
    void createOrderAlsoWritesOutboxEvent() {
        UUID customerId = UUID.randomUUID();
        List<OrderItem> items = List.of(OrderItem.of(UUID.randomUUID(), "Widget", 2, new BigDecimal("10.00")));
        when(orderRepository.save(any(Order.class))).thenAnswer(inv -> inv.getArgument(0));
        when(outboxEventRepository.save(any(OutboxEvent.class))).thenAnswer(inv -> inv.getArgument(0));
        ArgumentCaptor<OutboxEvent> captor = ArgumentCaptor.forClass(OutboxEvent.class);

        Order result = orderService.createOrder(customerId, items);

        verify(outboxEventRepository).save(captor.capture());
        OutboxEvent saved = captor.getValue();
        assertThat(saved.getAggregateId()).isEqualTo(result.getId());
        assertThat(saved.getEventType()).isEqualTo("OrderCreated");
        assertThat(saved.getPublishedAt()).isNull();
        assertThat(saved.getPayload()).contains(customerId.toString());
    }

    @Test
    void getOrderThrowsWhenMissing() {
        UUID id = UUID.randomUUID();
        when(orderRepository.findWithItemsById(id)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> orderService.getOrder(id))
                .isInstanceOf(OrderNotFoundException.class);
    }

    @Test
    void listOrdersWithNoFiltersDelegatesToFindAll() {
        Pageable pageable = PageRequest.of(0, 20);
        Page<Order> page = new PageImpl<>(List.of());
        when(orderRepository.findAll(pageable)).thenReturn(page);

        Page<Order> result = orderService.listOrders(null, null, pageable);

        assertThat(result).isSameAs(page);
        verify(orderRepository, never()).findByStatus(any(), any());
        verify(orderRepository, never()).findByCustomerId(any(), any());
        verify(orderRepository, never()).findByStatusAndCustomerId(any(), any(), any());
    }

    @Test
    void listOrdersWithStatusOnlyDelegatesToFindByStatus() {
        Pageable pageable = PageRequest.of(0, 20);
        Page<Order> page = new PageImpl<>(List.of());
        when(orderRepository.findByStatus(OrderStatus.PENDING, pageable)).thenReturn(page);

        Page<Order> result = orderService.listOrders(OrderStatus.PENDING, null, pageable);

        assertThat(result).isSameAs(page);
        verify(orderRepository, never()).findByCustomerId(any(), any());
        verify(orderRepository, never()).findByStatusAndCustomerId(any(), any(), any());
    }

    @Test
    void listOrdersWithCustomerIdOnlyDelegatesToFindByCustomerId() {
        UUID customerId = UUID.randomUUID();
        Pageable pageable = PageRequest.of(0, 20);
        Page<Order> page = new PageImpl<>(List.of());
        when(orderRepository.findByCustomerId(customerId, pageable)).thenReturn(page);

        Page<Order> result = orderService.listOrders(null, customerId, pageable);

        assertThat(result).isSameAs(page);
        verify(orderRepository, never()).findByStatus(any(), any());
        verify(orderRepository, never()).findByStatusAndCustomerId(any(), any(), any());
    }

    @Test
    void listOrdersWithStatusAndCustomerIdDelegatesToCombinedQuery() {
        UUID customerId = UUID.randomUUID();
        Pageable pageable = PageRequest.of(0, 20);
        Page<Order> page = new PageImpl<>(List.of());
        when(orderRepository.findByStatusAndCustomerId(OrderStatus.PENDING, customerId, pageable)).thenReturn(page);

        Page<Order> result = orderService.listOrders(OrderStatus.PENDING, customerId, pageable);

        assertThat(result).isSameAs(page);
        verify(orderRepository, never()).findByStatus(any(), any());
        verify(orderRepository, never()).findByCustomerId(any(), any());
    }

    @Test
    void updateStatusThrowsWhenMissing() {
        UUID id = UUID.randomUUID();
        when(orderRepository.findWithLockById(id)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> orderService.updateStatus(id, OrderStatus.PROCESSING))
                .isInstanceOf(OrderNotFoundException.class);
    }

    @Test
    void updateStatusDelegatesToDomainTransition() {
        UUID id = UUID.randomUUID();
        Order order = Order.create(UUID.randomUUID(),
                List.of(OrderItem.of(UUID.randomUUID(), "Widget", 1, new BigDecimal("5.00"))), FIXED_NOW);
        when(orderRepository.findWithLockById(id)).thenReturn(Optional.of(order));

        Order result = orderService.updateStatus(id, OrderStatus.PROCESSING);

        assertThat(result.getStatus()).isEqualTo(OrderStatus.PROCESSING);
    }

    @Test
    void cancelOrderThrowsWhenMissing() {
        UUID id = UUID.randomUUID();
        when(orderRepository.findWithLockById(id)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> orderService.cancelOrder(id))
                .isInstanceOf(OrderNotFoundException.class);
    }

    @Test
    void cancelOrderDelegatesToDomainCancel() {
        UUID id = UUID.randomUUID();
        Order order = Order.create(UUID.randomUUID(),
                List.of(OrderItem.of(UUID.randomUUID(), "Widget", 1, new BigDecimal("5.00"))), FIXED_NOW);
        when(orderRepository.findWithLockById(id)).thenReturn(Optional.of(order));

        Order result = orderService.cancelOrder(id);

        assertThat(result.getStatus()).isEqualTo(OrderStatus.CANCELLED);
    }

    @Test
    void promotePendingOrdersDelegatesToRepositoryWithCurrentTime() {
        when(orderRepository.promoteAllPendingToProcessing(FIXED_NOW)).thenReturn(3);

        int result = orderService.promotePendingOrders();

        assertThat(result).isEqualTo(3);
    }
}
