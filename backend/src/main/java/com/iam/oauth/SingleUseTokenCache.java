package com.iam.oauth;

import java.time.Duration;
import java.util.concurrent.Callable;
import org.springframework.cache.Cache;
import org.springframework.cache.support.SimpleValueWrapper;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * Lets all instances agree on which authorization codes and refresh tokens are being redeemed right now. Spring's
 * default keeps this in memory, where two instances could both accept the same code.
 *
 * <p>Errors are not caught: if Redis is down, redemption fails instead of losing its single-use guarantee.
 */
final class SingleUseTokenCache implements Cache {

    private static final String PREFIX = "iam:single-use:";
    private static final Duration LIFETIME = Duration.ofMinutes(5);

    private final StringRedisTemplate redis;

    SingleUseTokenCache(StringRedisTemplate redis) {
        this.redis = redis;
    }

    @Override
    public String getName() {
        return "single-use-tokens";
    }

    @Override
    public Object getNativeCache() {
        return redis;
    }

    @Override
    public ValueWrapper get(Object key) {
        return Boolean.TRUE.equals(redis.hasKey(PREFIX + key)) ? new SimpleValueWrapper(true) : null;
    }

    @Override
    public ValueWrapper putIfAbsent(Object key, Object value) {
        boolean claimed = Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(PREFIX + key, "1", LIFETIME));
        return claimed ? null : new SimpleValueWrapper(true);
    }

    @Override
    public void evict(Object key) {
        redis.delete(PREFIX + key);
    }

    @Override
    public <T> T get(Object key, Class<T> type) {
        throw new UnsupportedOperationException();
    }

    @Override
    public <T> T get(Object key, Callable<T> valueLoader) {
        throw new UnsupportedOperationException();
    }

    @Override
    public void put(Object key, Object value) {
        throw new UnsupportedOperationException();
    }

    @Override
    public void clear() {
        throw new UnsupportedOperationException();
    }
}
