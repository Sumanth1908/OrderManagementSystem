package com.example.oms.config;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.Cache;

import java.util.concurrent.Callable;

/**
 * Wraps a {@link Cache} to log every read as a HIT or MISS. {@code @Cacheable}'s AOP proxy
 * calls {@link #get(Object)} directly — a log statement inside the annotated method body
 * (e.g. {@code OrderController.getOrder}) only ever runs on a miss, since the proxy returns
 * the cached value without invoking the method at all on a hit. This is the only place that
 * sees both outcomes.
 */
@Slf4j
@RequiredArgsConstructor
class LoggingCache implements Cache {

    private final Cache delegate;

    @Override
    public String getName() {
        return delegate.getName();
    }

    @Override
    public Object getNativeCache() {
        return delegate.getNativeCache();
    }

    @Override
    public ValueWrapper get(Object key) {
        ValueWrapper value = delegate.get(key);
        log.info("Cache {} [{}] key={}", value != null ? "HIT" : "MISS", getName(), key);
        return value;
    }

    @Override
    public <T> T get(Object key, Class<T> type) {
        T value = delegate.get(key, type);
        log.info("Cache {} [{}] key={}", value != null ? "HIT" : "MISS", getName(), key);
        return value;
    }

    @Override
    public <T> T get(Object key, Callable<T> valueLoader) {
        return delegate.get(key, valueLoader);
    }

    @Override
    public void put(Object key, Object value) {
        delegate.put(key, value);
    }

    @Override
    public ValueWrapper putIfAbsent(Object key, Object value) {
        return delegate.putIfAbsent(key, value);
    }

    @Override
    public void evict(Object key) {
        delegate.evict(key);
    }

    @Override
    public boolean evictIfPresent(Object key) {
        return delegate.evictIfPresent(key);
    }

    @Override
    public void clear() {
        delegate.clear();
    }

    @Override
    public boolean invalidate() {
        return delegate.invalidate();
    }
}
