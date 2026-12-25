package com.iam.authorization;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.iam.common.persistence.Caches;
import com.iam.common.persistence.PgArrays;
import com.iam.common.tenancy.SystemTransactional;
import java.time.Duration;
import java.util.Set;
import java.util.UUID;
import org.springframework.context.annotation.Lazy;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Works out what a member may do. Results are cached under the organization's authorization version, which changes in
 * the same transaction as any role, permission or assignment. A stale entry is therefore never looked up again, on
 * this or any other instance, without having to broadcast invalidations.
 */
@Component
public class EffectiveAccessResolver {

    private record Key(UUID membershipId, long version) {}

    private final Cache<Key, EffectiveAccess> cache = Caffeine.newBuilder()
            .maximumSize(50_000)
            .expireAfterAccess(Duration.ofMinutes(30))
            .build();
    private final Loader loader;

    public EffectiveAccessResolver(@Lazy Loader loader) {
        this.loader = loader;
    }

    public EffectiveAccess resolve(UUID membershipId, long authzVersion) {
        return Caches.get(cache, new Key(membershipId, authzVersion), key -> loader.load(membershipId));
    }

    /** Reads past the cache, for callers that do not have the current version at hand. */
    public EffectiveAccess load(UUID membershipId) {
        return loader.load(membershipId);
    }

    /** Separate bean so the transaction opens only on a cache miss. */
    @Component
    public static class Loader {

        private final JdbcClient jdbc;

        public Loader(JdbcClient jdbc) {
            this.jdbc = jdbc;
        }

        @SystemTransactional(readOnly = true)
        public EffectiveAccess load(UUID membershipId) {
            return jdbc.sql("""
                            WITH RECURSIVE held AS (
                                SELECT r.id, r.key, r.parent_role_id
                                FROM user_roles ur JOIN roles r ON r.id = ur.role_id
                                WHERE ur.membership_id = :membershipId AND r.application_id IS NULL
                                UNION
                                SELECT p.id, p.key, p.parent_role_id
                                FROM held h JOIN roles p ON p.id = h.parent_role_id
                            )
                            SELECT coalesce(array_agg(DISTINCT held.key), '{}') AS roles,
                                   coalesce(array_agg(DISTINCT p.key) FILTER (WHERE p.key IS NOT NULL), '{}') AS permissions
                            FROM held
                            LEFT JOIN role_permissions rp ON rp.role_id = held.id
                            LEFT JOIN permissions p ON p.id = rp.permission_id AND p.application_id IS NULL
                            """)
                    .param("membershipId", membershipId)
                    .query((rs, row) -> new EffectiveAccess(
                            Set.copyOf(PgArrays.strings(rs, "roles")), Set.copyOf(PgArrays.strings(rs, "permissions"))))
                    .single();
        }
    }
}
