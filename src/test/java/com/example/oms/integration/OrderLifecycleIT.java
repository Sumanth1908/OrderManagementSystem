package com.example.oms.integration;

import com.example.oms.domain.OrderStatus;
import com.example.oms.repository.OrderRepository;
import com.example.oms.support.AbstractIntegrationTest;
import com.example.oms.web.dto.CreateOrderRequest;
import com.example.oms.web.dto.OrderItemRequest;
import com.example.oms.web.dto.OrderResponse;
import com.example.oms.web.dto.UpdateOrderStatusRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.TestPropertySource;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = "order.promotion.enabled=false")
class OrderLifecycleIT extends AbstractIntegrationTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private OrderRepository orderRepository;

    @BeforeEach
    void cleanBefore() {
        orderRepository.deleteAll();
    }

    @AfterEach
    void cleanAfter() {
        orderRepository.deleteAll();
    }

    private CreateOrderRequest sampleRequest() {
        return new CreateOrderRequest(UUID.randomUUID(),
                List.of(new OrderItemRequest(UUID.randomUUID(), "Widget", 2, new BigDecimal("10.00"))));
    }

    private ResponseEntity<OrderResponse> putStatus(UUID id, OrderStatus status) {
        return restTemplate.exchange("/api/v1/orders/{id}/status", HttpMethod.PUT,
                new HttpEntity<>(new UpdateOrderStatusRequest(status)), OrderResponse.class, id);
    }

    @Test
    void fullLifecycleCreateToDelivered() {
        ResponseEntity<OrderResponse> createResponse =
                restTemplate.postForEntity("/api/v1/orders", sampleRequest(), OrderResponse.class);
        assertThat(createResponse.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(createResponse.getHeaders().getLocation()).isNotNull();
        OrderResponse created = createResponse.getBody();
        assertThat(created).isNotNull();
        assertThat(created.status()).isEqualTo(OrderStatus.PENDING);
        assertThat(created.totalAmount()).isEqualByComparingTo("20.00");
        UUID id = created.id();

        ResponseEntity<OrderResponse> getResponse =
                restTemplate.getForEntity("/api/v1/orders/{id}", OrderResponse.class, id);
        assertThat(getResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(getResponse.getBody()).isNotNull();
        assertThat(getResponse.getBody().items()).hasSize(1);

        ResponseEntity<OrderResponse> toProcessing = putStatus(id, OrderStatus.PROCESSING);
        assertThat(toProcessing.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(toProcessing.getBody()).isNotNull();
        assertThat(toProcessing.getBody().status()).isEqualTo(OrderStatus.PROCESSING);

        ResponseEntity<OrderResponse> repeatSame = putStatus(id, OrderStatus.PROCESSING);
        assertThat(repeatSame.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(repeatSame.getBody()).isNotNull();
        assertThat(repeatSame.getBody().status()).isEqualTo(OrderStatus.PROCESSING);

        ResponseEntity<OrderResponse> toShipped = putStatus(id, OrderStatus.SHIPPED);
        assertThat(toShipped.getStatusCode()).isEqualTo(HttpStatus.OK);

        ResponseEntity<OrderResponse> toDelivered = putStatus(id, OrderStatus.DELIVERED);
        assertThat(toDelivered.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(toDelivered.getBody()).isNotNull();
        assertThat(toDelivered.getBody().status()).isEqualTo(OrderStatus.DELIVERED);

        ResponseEntity<ProblemDetail> illegal = restTemplate.exchange("/api/v1/orders/{id}/status", HttpMethod.PUT,
                new HttpEntity<>(new UpdateOrderStatusRequest(OrderStatus.PENDING)), ProblemDetail.class, id);
        assertThat(illegal.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void cancelThenReCancelReturns409() {
        ResponseEntity<OrderResponse> createResponse =
                restTemplate.postForEntity("/api/v1/orders", sampleRequest(), OrderResponse.class);
        UUID id = createResponse.getBody().id();

        ResponseEntity<OrderResponse> cancelResponse =
                restTemplate.postForEntity("/api/v1/orders/{id}/cancel", null, OrderResponse.class, id);
        assertThat(cancelResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(cancelResponse.getBody()).isNotNull();
        assertThat(cancelResponse.getBody().status()).isEqualTo(OrderStatus.CANCELLED);

        ResponseEntity<ProblemDetail> reCancel =
                restTemplate.postForEntity("/api/v1/orders/{id}/cancel", null, ProblemDetail.class, id);
        assertThat(reCancel.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void promoteThenCancelReturns409() {
        ResponseEntity<OrderResponse> createResponse =
                restTemplate.postForEntity("/api/v1/orders", sampleRequest(), OrderResponse.class);
        UUID id = createResponse.getBody().id();

        int promoted = orderRepository.promoteAllPendingToProcessing(Instant.now());
        assertThat(promoted).isEqualTo(1);

        ResponseEntity<ProblemDetail> cancelResponse =
                restTemplate.postForEntity("/api/v1/orders/{id}/cancel", null, ProblemDetail.class, id);
        assertThat(cancelResponse.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void listOrdersFiltersByStatusAndPaginates() {
        restTemplate.postForEntity("/api/v1/orders", sampleRequest(), OrderResponse.class);
        restTemplate.postForEntity("/api/v1/orders", sampleRequest(), OrderResponse.class);

        ResponseEntity<Map<String, Object>> response = restTemplate.exchange(
                "/api/v1/orders?status=PENDING&size=1", HttpMethod.GET, null,
                new ParameterizedTypeReference<Map<String, Object>>() {
                });

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        Map<String, Object> body = response.getBody();
        assertThat(body).isNotNull();
        assertThat((List<?>) body.get("content")).hasSize(1);
        assertThat(body.get("totalElements")).isEqualTo(2);
        assertThat(body.get("size")).isEqualTo(1);
    }

    @Test
    void listOrdersCapsPageSizeAtMax() {
        ResponseEntity<Map<String, Object>> response = restTemplate.exchange(
                "/api/v1/orders?size=500", HttpMethod.GET, null,
                new ParameterizedTypeReference<Map<String, Object>>() {
                });

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().get("size")).isEqualTo(100);
    }

    @Test
    void listOrdersRejectsInvalidSortField() {
        ResponseEntity<ProblemDetail> response =
                restTemplate.getForEntity("/api/v1/orders?sort=nosuchfield", ProblemDetail.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }
}
