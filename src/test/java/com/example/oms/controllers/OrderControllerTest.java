package com.example.oms.controllers;

import com.example.oms.domain.Order;
import com.example.oms.domain.OrderItem;
import com.example.oms.domain.OrderStatus;
import com.example.oms.exceptions.InvalidStatusTransitionException;
import com.example.oms.exceptions.OrderNotCancellableException;
import com.example.oms.exceptions.OrderNotFoundException;
import com.example.oms.service.OrderService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(OrderController.class)
class OrderControllerTest {

    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private OrderService orderService;

    private Order sampleOrder(OrderStatus status) {
        OrderItem item = OrderItem.of(UUID.randomUUID(), "Widget", 2, new BigDecimal("10.00"));
        Order order = Order.create(UUID.randomUUID(), List.of(item), NOW);
        if (status != OrderStatus.PENDING) {
            order.transitionTo(status, NOW);
        }
        return order;
    }

    @Test
    void createOrderReturns201WithLocation() throws Exception {
        Order created = sampleOrder(OrderStatus.PENDING);
        when(orderService.createOrder(any(), any())).thenReturn(created);

        String body = """
                {
                  "customerId": "%s",
                  "items": [{"productId": "%s", "productName": "Widget", "quantity": 2, "unitPrice": 10.00}]
                }
                """.formatted(UUID.randomUUID(), UUID.randomUUID());

        mockMvc.perform(post("/api/v1/orders").contentType("application/json").content(body))
                .andExpect(status().isCreated())
                .andExpect(header().exists("Location"))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.totalAmount").value(20.00));
    }

    @Test
    void createOrderRejectsEmptyItems() throws Exception {
        String body = """
                {"customerId": "%s", "items": []}
                """.formatted(UUID.randomUUID());

        mockMvc.perform(post("/api/v1/orders").contentType("application/json").content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors").isArray());
    }

    @Test
    void getOrderReturns404WhenMissing() throws Exception {
        UUID id = UUID.randomUUID();
        when(orderService.getOrder(id)).thenThrow(new OrderNotFoundException(id));

        mockMvc.perform(get("/api/v1/orders/{id}", id))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.orderId").value(id.toString()));
    }

    @Test
    void getOrderRejectsNonUuidPathVariable() throws Exception {
        mockMvc.perform(get("/api/v1/orders/{id}", "not-a-uuid"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void updateStatusSameStatusIsNoOp() throws Exception {
        UUID id = UUID.randomUUID();
        Order order = sampleOrder(OrderStatus.PENDING);
        when(orderService.updateStatus(eq(id), eq(OrderStatus.PENDING))).thenReturn(order);

        mockMvc.perform(put("/api/v1/orders/{id}/status", id)
                        .contentType("application/json")
                        .content("{\"status\":\"PENDING\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING"));
    }

    @Test
    void updateStatusReturns409OnIllegalTransition() throws Exception {
        UUID id = UUID.randomUUID();
        when(orderService.updateStatus(eq(id), eq(OrderStatus.SHIPPED)))
                .thenThrow(new InvalidStatusTransitionException(id, OrderStatus.PENDING, OrderStatus.SHIPPED));

        mockMvc.perform(put("/api/v1/orders/{id}/status", id)
                        .contentType("application/json")
                        .content("{\"status\":\"SHIPPED\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.currentStatus").value("PENDING"))
                .andExpect(jsonPath("$.requestedStatus").value("SHIPPED"));
    }

    @Test
    void updateStatusRejectsUnknownEnumValue() throws Exception {
        UUID id = UUID.randomUUID();

        mockMvc.perform(put("/api/v1/orders/{id}/status", id)
                        .contentType("application/json")
                        .content("{\"status\":\"NOT_A_STATUS\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void cancelOrderReturns409WhenNotPending() throws Exception {
        UUID id = UUID.randomUUID();
        when(orderService.cancelOrder(id))
                .thenThrow(new OrderNotCancellableException(id, OrderStatus.PROCESSING));

        mockMvc.perform(post("/api/v1/orders/{id}/cancel", id))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.currentStatus").value("PROCESSING"));
    }

    @Test
    void cancelOrderReturns200OnSuccess() throws Exception {
        UUID id = UUID.randomUUID();
        Order cancelled = sampleOrder(OrderStatus.PENDING);
        cancelled.cancel(NOW);
        when(orderService.cancelOrder(id)).thenReturn(cancelled);

        mockMvc.perform(post("/api/v1/orders/{id}/cancel", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));
    }

    @Test
    void listOrdersReturnsPageEnvelopeOfSummaries() throws Exception {
        Order order = sampleOrder(OrderStatus.PENDING);
        Pageable pageable = PageRequest.of(0, 20, Sort.by(Sort.Direction.DESC, "createdAt"));
        when(orderService.listOrders(isNull(), isNull(), any())).thenReturn(new PageImpl<>(List.of(order), pageable, 1));

        mockMvc.perform(get("/api/v1/orders"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isArray())
                .andExpect(jsonPath("$.content[0].status").value("PENDING"))
                .andExpect(jsonPath("$.content[0].items").doesNotExist())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.totalElements").value(1));
    }

    @Test
    void listOrdersFiltersByCustomerId() throws Exception {
        UUID customerId = UUID.randomUUID();
        Order order = sampleOrder(OrderStatus.PENDING);
        Pageable pageable = PageRequest.of(0, 20, Sort.by(Sort.Direction.DESC, "createdAt"));
        when(orderService.listOrders(isNull(), eq(customerId), any()))
                .thenReturn(new PageImpl<>(List.of(order), pageable, 1));

        mockMvc.perform(get("/api/v1/orders").param("customerId", customerId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isArray())
                .andExpect(jsonPath("$.totalElements").value(1));
    }

    @Test
    void listOrdersRejectsInvalidStatusFilter() throws Exception {
        mockMvc.perform(get("/api/v1/orders").param("status", "NOT_A_STATUS"))
                .andExpect(status().isBadRequest());
    }
}
