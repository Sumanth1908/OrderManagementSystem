package com.example.oms.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.jsontype.BasicPolymorphicTypeValidator;
import com.fasterxml.jackson.databind.jsontype.PolymorphicTypeValidator;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.autoconfigure.cache.RedisCacheManagerBuilderCustomizer;
import org.springframework.cache.CacheManager;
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
@Slf4j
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
                        .fromSerializer(ordersRedisSerializer(objectMapper)));
        return builder -> builder.withCacheConfiguration(ORDERS_CACHE, ordersConfig);
    }

    /**
     * Built via {@code GenericJackson2JsonRedisSerializer.builder()} rather than the plain
     * {@code new GenericJackson2JsonRedisSerializer(objectMapper)} constructor — the
     * constructor uses the given mapper completely as-is, with no type metadata embedded in
     * the JSON, so on read it falls back to deserializing as {@code Object.class}, and
     * Jackson's default for an untyped JSON object is a {@code LinkedHashMap}, which then
     * fails to cast to the controller method's actual return type (e.g. {@code OrderResponse})
     * with a {@code ClassCastException}. The builder's default typing (when
     * {@code .defaultTyping(...)} isn't called at all) wires up the same
     * {@code @class}-as-property scheme this class uses when reading its own output, which
     * correctly covers root-level record DTOs — hand-rolling this via
     * {@code ObjectMapper.activateDefaultTyping} directly is easy to get subtly wrong (e.g.
     * {@code DefaultTyping.NON_FINAL} silently skips records, since they're implicitly
     * {@code final}; the wrapping style must match what this serializer expects on read).
     * A copy of the shared {@link ObjectMapper} is used (not the bean itself) so the type
     * metadata stays scoped to Redis — mutating the shared bean would leak {@code @class}
     * properties into HTTP JSON responses and Kafka event payloads too. The
     * {@link PolymorphicTypeValidator} restricts deserialization to our own package, so a
     * tampered {@code @class} value in Redis can't be used to instantiate an arbitrary class.
     */
    GenericJackson2JsonRedisSerializer ordersRedisSerializer(ObjectMapper objectMapper) {
        // The builder's default typing embeds @class for every non-natural value regardless of
        // finality (unlike DefaultTyping.NON_FINAL), which includes plain JDK value types used in
        // our DTOs — BigDecimal, UUID, Instant, List — not just our own classes, so the validator
        // has to allow those package prefixes too or deserialization rejects them individually.
        PolymorphicTypeValidator typeValidator = BasicPolymorphicTypeValidator.builder()
                .allowIfSubType("com.example.oms.")
                .allowIfSubType("java.math.")
                .allowIfSubType("java.time.")
                .allowIfSubType("java.util.")
                .build();
        ObjectMapper redisObjectMapper = objectMapper.copy();
        redisObjectMapper.setPolymorphicTypeValidator(typeValidator);
        // .defaultTyping(true) is required even though it looks like the default: the builder only
        // defaults to "on" when it creates its own internal ObjectMapper. Supplying our own via
        // .objectMapper(...) makes it assume typing is already configured and silently skip this
        // step unless asked explicitly, falling straight back to the LinkedHashMap bug above.
        return GenericJackson2JsonRedisSerializer.builder()
                .objectMapper(redisObjectMapper)
                .defaultTyping(true)
                .build();
    }

    /**
     * Wraps the auto-configured {@link CacheManager} in a {@link LoggingCacheManager} so every
     * cache read logs HIT or MISS — see {@link LoggingCache} for why this has to happen at the
     * {@code Cache} level rather than inside {@code @Cacheable} methods. Declared {@code static}
     * so this post-processor is available before {@code CacheConfig}'s own {@code @Bean} methods
     * (which have injected parameters) would otherwise force early bean instantiation.
     */
    @Bean
    static BeanPostProcessor cacheManagerLoggingPostProcessor() {
        return new BeanPostProcessor() {
            @Override
            public Object postProcessAfterInitialization(Object bean, String beanName) {
                if (bean instanceof CacheManager cacheManager) {
                    log.info("Wrapping CacheManager bean '{}' with hit/miss logging", beanName);
                    return new LoggingCacheManager(cacheManager);
                }
                return bean;
            }
        };
    }
}