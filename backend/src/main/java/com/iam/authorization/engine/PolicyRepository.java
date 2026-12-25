package com.iam.authorization.engine;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.iam.authorization.engine.AccessPolicyRule.Effect;
import com.iam.common.persistence.Caches;
import com.iam.common.persistence.PgArrays;
import com.iam.common.tenancy.SystemTransactional;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.context.annotation.Lazy;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** Serves compiled policies from memory, keyed by the organization's authorization version. */
@Component
public class PolicyRepository {

    private record Key(UUID organizationId, long version) {}

    private final Cache<Key, List<AccessPolicyRule>> cache = Caffeine.newBuilder()
            .maximumSize(5_000)
            .expireAfterAccess(Duration.ofHours(1))
            .build();
    private final Loader loader;

    public PolicyRepository(@Lazy Loader loader) {
        this.loader = loader;
    }

    /** @param authzVersion the version read together with the caller's session, so a hit costs no query */
    public List<AccessPolicyRule> enabledPolicies(UUID organizationId, long authzVersion) {
        return Caches.get(cache, new Key(organizationId, authzVersion), key -> loader.load(organizationId));
    }

    /** Separate bean so the transaction opens only on a cache miss. */
    @Component
    public static class Loader {

        private static final TypeReference<Map<String, Object>> JSON_OBJECT = new TypeReference<>() {};

        private final JdbcClient jdbc;
        private final JsonMapper json;

        public Loader(JdbcClient jdbc, JsonMapper json) {
            this.jdbc = jdbc;
            this.json = json;
        }

        @SystemTransactional(readOnly = true)
        public List<AccessPolicyRule> load(UUID organizationId) {
            return jdbc.sql("""
                            SELECT id, name, application_id, effect, actions, conditions::text AS conditions
                            FROM access_policies
                            WHERE organization_id = :id AND enabled
                            ORDER BY effect DESC, name
                            """)
                    .param("id", organizationId)
                    .query((rs, row) -> new AccessPolicyRule(
                            rs.getObject("id", UUID.class),
                            rs.getString("name"),
                            rs.getObject("application_id", UUID.class),
                            Effect.valueOf(rs.getString("effect")),
                            Set.copyOf(PgArrays.strings(rs, "actions")),
                            ConditionParser.parse(json.readValue(rs.getString("conditions"), JSON_OBJECT))))
                    .list();
        }
    }
}
