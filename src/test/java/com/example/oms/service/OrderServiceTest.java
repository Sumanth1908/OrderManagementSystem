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
