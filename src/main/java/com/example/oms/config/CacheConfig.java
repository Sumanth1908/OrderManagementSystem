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

@Configuration
@EnableCaching
public class CacheConfig {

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