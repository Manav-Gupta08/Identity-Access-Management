package com.iam.common.web;

import com.iam.common.crypto.Hashing;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Optional;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * Short-lived state shared between instances, such as a sign-in waiting for its second factor. Keys are hashed, so
 * someone who can read Redis still cannot continue another person's flow.
 */
@Component
public class EphemeralStore {

    private final StringRedisTemplate redis;
    private final JsonMapper json;

    public EphemeralStore(StringRedisTemplate redis, JsonMapper json) {
        this.redis = redis;
        this.json = json;
    }

    public void put(String kind, String id, Object value, Duration lifetime) {
        redis.opsForValue().set(key(kind, id), json.writeValueAsString(value), lifetime);
    }

    public <T> Optional<T> get(String kind, String id, Class<T> type) {
        return Optional.ofNullable(redis.opsForValue().get(key(kind, id))).map(value -> json.readValue(value, type));
    }

    /** Reads and deletes atomically, so a value can be consumed only once. */
    public <T> Optional<T> take(String kind, String id, Class<T> type) {
        return Optional.ofNullable(redis.opsForValue().getAndDelete(key(kind, id)))
                .map(value -> json.readValue(value, type));
    }

    public void remove(String kind, String id) {
        redis.delete(key(kind, id));
    }

    /** Counts uses of an entry; the counter disappears together with the entry's lifetime. */
    public long increment(String kind, String id, Duration lifetime) {
        String key = key(kind + ":count", id);
        Long count = redis.opsForValue().increment(key);
        if (count != null && count == 1) {
            redis.expire(key, lifetime);
        }
        return count == null ? 0 : count;
    }

    private static String key(String kind, String id) {
        return "iam:" + kind + ":" + HexFormat.of().formatHex(Hashing.sha256(id));
    }
}
