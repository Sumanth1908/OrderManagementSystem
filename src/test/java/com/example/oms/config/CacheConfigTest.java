package com.example.oms.config;

import com.example.oms.domain.OrderStatus;
import com.example.oms.dto.OrderItemResponse;
import com.example.oms.dto.OrderResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.serializer.GenericJackson2JsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializer;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Regression test for a real bug: {@code GenericJackson2JsonRedisSerializer(ObjectMapper)}
 * uses the given mapper as-is, with no type metadata embedded in the JSON unless the mapper
 * has default typing activated. Without it, a cache hit deserializes into a {@code LinkedHashMap}
 * instead of the original DTO type, and the controller's cast to that type throws
 * {@code ClassCastException} — this only ever surfaces on a cache hit, never a miss, which is
 * why it went unnoticed until cache hit/miss logging made hits easy to trigger deliberately.
 */
class CacheConfigTest {

    private final CacheConfig cacheConfig = new CacheConfig();

    @Test
    void orderResponseSurvivesARedisSerializationRoundTripAsItsOwnType() {
        RedisSerializer<Object> serializer =
                cacheConfig.ordersRedisSerializer(new ObjectMapper().findAndRegisterModules());

        OrderResponse original = new OrderResponse(
                UUID.randomUUID(), UUID.randomUUID(), OrderStatus.PENDING, new BigDecimal("20.00"),
                List.of(new OrderItemResponse(UUID.randomUUID(), UUID.randomUUID(), "Widget", 2,
                        new BigDecimal("10.00"), new BigDecimal("20.00"))),
                Instant.parse("2026-01-01T00:00:00Z"), Instant.parse("2026-01-01T00:00:00Z"));

        byte[] serialized = serializer.serialize(original);
        Object deserialized = serializer.deserialize(serialized);

        assertThat(deserialized)
                .isInstanceOf(OrderResponse.class)
                .isEqualTo(original);
    }

    @Test
    void withoutTypeMetadataARoundTripLosesTheConcreteType() {
        // Reproduces the bug directly: the plain ObjectMapper (no default typing) is exactly
        // what CacheConfig used before the fix.
        ObjectMapper plainMapper = new ObjectMapper().findAndRegisterModules();
        RedisSerializer<Object> serializer = new GenericJackson2JsonRedisSerializer(plainMapper);

        OrderResponse original = new OrderResponse(
                UUID.randomUUID(), UUID.randomUUID(), OrderStatus.PENDING, new BigDecimal("20.00"),
                List.of(), Instant.parse("2026-01-01T00:00:00Z"), Instant.parse("2026-01-01T00:00:00Z"));

        byte[] serialized = serializer.serialize(original);
        Object deserialized = serializer.deserialize(serialized);

        assertThat(deserialized).isNotInstanceOf(OrderResponse.class);
    }
}
