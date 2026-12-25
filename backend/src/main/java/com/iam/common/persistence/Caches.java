package com.iam.common.persistence;

import com.github.benmanes.caffeine.cache.Cache;
import java.util.function.Function;

/** Caches filled from the database. */
public final class Caches {

    private Caches() {}

    /**
     * Loads a missing value without holding the cache's lock, unlike {@link Cache#get(Object, Function)}. Virtual
     * threads that wait for a database connection inside that lock occupy the few threads that carry them, and those
     * who should give a connection back could no longer run. Loading a value twice at the same moment is harmless.
     */
    public static <K, V> V get(Cache<K, V> cache, K key, Function<? super K, ? extends V> loader) {
        V known = cache.getIfPresent(key);
        if (known != null) {
            return known;
        }
        V loaded = loader.apply(key);
        cache.put(key, loaded);
        return loaded;
    }
}
