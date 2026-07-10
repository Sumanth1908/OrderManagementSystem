package com.example.oms.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.cache.RedisCacheManagerBuilderCustomizer;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.serializer.GenericJackson2JsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializationContext;

import java.time.Duration;

/**
 * Wires the Redis-backed cache used by {@link com.example.oms.controllers.OrderController#getOrder}.
 * Values are serialized as JSON via the app's own {@link ObjectMapper} bean (so {@code Instant}
 * fields serialize correctly) rather than JDK serialization, and expire after a configurable
 * TTL as a safety net alongside the explicit {@code @CacheEvict} calls on every write path.
 */
@Configuration
@EnableCaching
public class CacheConfig {

    /** Cache name shared by every {@code @Cacheable}/{@code @CacheEvict} annotation touching orders. */
    public static final String ORDERS_CACHE = "orders";

    @Bean
    public RedisCacheManagerBuilderCustomizer ordersCacheCustomizer(
            ObjectMapper objectMapper,
            @Value("${order.cache.orders-ttl-seconds:600}") long ordersTtlSeconds) {
        RedisCacheConfiguration ordersConfig = RedisCacheConfiguration.defaultCacheConfig()
                .entryTtl(Duration.ofSeconds(ordersTtlSeconds))
                .serializeValuesWith(RedisSerializationContext.SerializationPair
                        .fromSerializer(new GenericJackson2JsonRedisSerializer(objectMapper)));
        return builder -> builder.withCacheConfiguration(ORDERS_CACHE, ordersConfig);
    }
}