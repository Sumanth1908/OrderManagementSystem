package com.example.oms.config;

import org.junit.jupiter.api.Test;
import org.springframework.cache.Cache;
import org.springframework.cache.concurrent.ConcurrentMapCache;

import static org.assertj.core.api.Assertions.assertThat;

class LoggingCacheTest {

    private final Cache delegate = new ConcurrentMapCache("orders");
    private final LoggingCache loggingCache = new LoggingCache(delegate);

    @Test
    void getReturnsNullOnMissWithoutTouchingTheEntry() {
        assertThat(loggingCache.get("missing-key")).isNull();
    }

    @Test
    void getReturnsTheWrappedValueOnHit() {
        delegate.put("order-1", "cached-value");

        Cache.ValueWrapper wrapper = loggingCache.get("order-1");

        assertThat(wrapper).isNotNull();
        assertThat(wrapper.get()).isEqualTo("cached-value");
    }

    @Test
    void putThenGetIsAHit() {
        loggingCache.put("order-2", "value");

        assertThat(loggingCache.get("order-2").get()).isEqualTo("value");
    }

    @Test
    void evictThenGetIsAMiss() {
        loggingCache.put("order-3", "value");
        loggingCache.evict("order-3");

        assertThat(loggingCache.get("order-3")).isNull();
    }

    @Test
    void delegatesNameAndNativeCache() {
        assertThat(loggingCache.getName()).isEqualTo("orders");
        assertThat(loggingCache.getNativeCache()).isSameAs(delegate.getNativeCache());
    }
}
