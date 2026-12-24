package com.iam.common.web;

import com.iam.common.crypto.Hashing;
import com.iam.common.error.ApiException;
import com.iam.common.error.ErrorCode;
import java.util.HexFormat;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

/**
 * Sliding-window limiter shared by all instances. The window blends the current and previous minute, which avoids the
 * double burst a fixed window allows at its boundary while storing just two counters per key.
 *
 * <p>If Redis is unreachable, requests pass and the outage is logged. Account lockout lives in PostgreSQL and keeps
 * protecting passwords in the meantime.
 */
@Component
public class RateLimiter {

    private static final Logger log = LoggerFactory.getLogger(RateLimiter.class);
    private static final int WINDOW_SECONDS = 60;

    private static final RedisScript<Long> SCRIPT = new DefaultRedisScript<>("""
            local now = redis.call('TIME')
            local window = tonumber(ARGV[2])
            local bucket = math.floor(now[1] / window)
            local elapsed = (now[1] % window) / window
            local current = KEYS[1] .. ':' .. bucket
            local previous = tonumber(redis.call('GET', KEYS[1] .. ':' .. (bucket - 1)) or '0')
            local count = tonumber(redis.call('GET', current) or '0')
            if previous * (1 - elapsed) + count >= tonumber(ARGV[1]) then
                return math.ceil(window * (1 - elapsed))
            end
            redis.call('INCR', current)
            redis.call('EXPIRE', current, window * 2)
            return 0
            """, Long.class);

    private final StringRedisTemplate redis;

    public RateLimiter(StringRedisTemplate redis) {
        this.redis = redis;
    }

    /** @param subject hashed before use, because keys may otherwise expose addresses */
    public void check(String action, Object subject, int perMinute) {
        long retryAfter = tryAcquire(action, subject, perMinute);
        if (retryAfter > 0) {
            throw new ApiException(ErrorCode.RATE_LIMITED).with("retryAfterSeconds", retryAfter);
        }
    }

    /** @return zero when allowed, otherwise the seconds to wait */
    public long tryAcquire(String action, Object subject, int perMinute) {
        String digest = HexFormat.of().formatHex(Hashing.sha256(String.valueOf(subject)), 0, 16);
        // The hash tag keeps both buckets of a key on one Redis Cluster slot.
        String key = "idx:rate:" + action + ":{" + digest + "}";
        try {
            Long wait = redis.execute(SCRIPT, List.of(key), String.valueOf(perMinute), String.valueOf(WINDOW_SECONDS));
            return wait == null ? 0 : wait;
        } catch (DataAccessException ex) {
            log.error("Rate limiting is unavailable; allowing the request", ex);
            return 0;
        }
    }
}
