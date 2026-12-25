package com.iam.authorization.policy;

import com.iam.audit.AuditEvent;
import com.iam.audit.AuditEventType;
import com.iam.audit.AuditService;
import com.iam.authorization.AuthorizationVersion;
import com.iam.authorization.engine.AccessPolicyRule.Effect;
import com.iam.authorization.engine.AttributeSource;
import com.iam.authorization.engine.ConditionParser;
import com.iam.common.error.ApiException;
import com.iam.common.persistence.Ids;
import com.iam.common.persistence.PgArrays;
import com.iam.common.persistence.Times;
import com.iam.common.security.CurrentAccess;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

@Service
class AccessPolicyService {

    private static final TypeReference<Map<String, Object>> JSON_OBJECT = new TypeReference<>() {};
    private static final String TARGET = "ACCESS_POLICY";

    /** Policies may not restrict policy management itself, or one mistake could lock everyone out for good. */
    private static final Set<String> PROTECTED = Set.of("policies.read", "policies.manage");

    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final AuthorizationVersion version;
    private final AuditService audit;

    AccessPolicyService(JdbcClient jdbc, JsonMapper json, AuthorizationVersion version, AuditService audit) {
        this.jdbc = jdbc;
        this.json = json;
        this.version = version;
        this.audit = audit;
    }

    record Definition(
            String name,
            String description,
            Effect effect,
            UUID applicationId,
            Set<String> actions,
            Map<String, Object> conditions,
            boolean enabled) {}

    record PolicyView(
            UUID id,
            String name,
            String description,
            Effect effect,
            UUID applicationId,
            String applicationName,
            List<String> actions,
            Map<String, Object> conditions,
            boolean enabled,
            Instant createdAt,
            Instant updatedAt,
            long version) {}

    @Transactional(readOnly = true)
    public List<PolicyView> list() {
        return query("TRUE", null);
    }

    @Transactional(readOnly = true)
    public PolicyView get(UUID id) {
        return query("p.id = :id", id).stream().findFirst().orElseThrow(() -> ApiException.notFound("Access policy"));
    }

    @Transactional
    public PolicyView create(Definition definition) {
        UUID organizationId = CurrentAccess.require().organizationId();
        check(definition, organizationId, null);
        UUID id = Ids.next();
        jdbc.sql("""
                        INSERT INTO access_policies (id, organization_id, application_id, name, description, effect,
                            actions, conditions, enabled)
                        VALUES (:id, :organizationId, :applicationId, :name, :description, :effect, :actions,
                            cast(:conditions AS jsonb), :enabled)
                        """)
                .param("id", id)
                .param("organizationId", organizationId)
                .params(columns(definition))
                .update();
        return saved(id, organizationId, AuditEventType.ACCESS_POLICY_CREATED);
    }

    @Transactional
    public PolicyView update(UUID id, Definition definition, long expectedVersion) {
        UUID organizationId = CurrentAccess.require().organizationId();
        get(id);
        check(definition, organizationId, id);
        int updated = jdbc.sql("""
                        UPDATE access_policies SET application_id = :applicationId, name = :name,
                            description = :description, effect = :effect, actions = :actions,
                            conditions = cast(:conditions AS jsonb), enabled = :enabled, updated_at = now(),
                            version = version + 1
                        WHERE id = :id AND organization_id = :organizationId AND version = :version
                        """)
                .param("id", id)
                .param("organizationId", organizationId)
                .param("version", expectedVersion)
                .params(columns(definition))
                .update();
        if (updated == 0) {
            throw new ObjectOptimisticLockingFailureException(TARGET, id);
        }
        return saved(id, organizationId, AuditEventType.ACCESS_POLICY_UPDATED);
    }

    @Transactional
    public void delete(UUID id) {
        UUID organizationId = CurrentAccess.require().organizationId();
        PolicyView policy = get(id);
        jdbc.sql("DELETE FROM access_policies WHERE id = :id AND organization_id = :organizationId")
                .param("id", id)
                .param("organizationId", organizationId)
                .update();
        version.bump(organizationId);
        audit.record(AuditEvent.of(AuditEventType.ACCESS_POLICY_DELETED).target(TARGET, id, policy.name()));
    }

    private PolicyView saved(UUID id, UUID organizationId, AuditEventType type) {
        version.bump(organizationId);
        PolicyView policy = get(id);
        audit.record(AuditEvent.of(type)
                .target(TARGET, id, policy.name())
                .with("effect", policy.effect())
                .with("enabled", policy.enabled()));
        return policy;
    }

    private Map<String, Object> columns(Definition definition) {
        Map<String, Object> columns = new HashMap<>();
        columns.put("applicationId", definition.applicationId());
        columns.put("name", definition.name().trim());
        columns.put("description", definition.description());
        columns.put("effect", definition.effect().name());
        columns.put("actions", PgArrays.of(definition.actions()));
        columns.put("conditions", json.writeValueAsString(definition.conditions()));
        columns.put("enabled", definition.enabled());
        return columns;
    }

    private void check(Definition definition, UUID organizationId, UUID id) {
        ConditionParser.parse(definition.conditions());
        Set<String> management = new HashSet<>(definition.actions());
        boolean coversApplications = management.remove(AttributeSource.APPLICATION_ACCESS);
        if (management.stream().anyMatch(PROTECTED::contains)) {
            throw ApiException.invalid("actions", "policy management cannot be restricted by a policy");
        }
        if (!management.isEmpty()) {
            int known = jdbc.sql("SELECT count(*) FROM permissions WHERE application_id IS NULL AND key = ANY (:keys)")
                    .param("keys", PgArrays.of(management))
                    .query(Integer.class)
                    .single();
            if (known != management.size()) {
                throw ApiException.invalid("actions", "contains an unknown action");
            }
            if (definition.effect() == Effect.ALLOW) {
                throw ApiException.invalid(
                        "effect", "management actions are allowed through roles; policies can only deny them");
            }
            if (definition.applicationId() != null) {
                throw ApiException.invalid("applicationId", "applies only to application access");
            }
        }
        if (definition.applicationId() != null && coversApplications) {
            boolean exists = jdbc.sql(
                            "SELECT EXISTS (SELECT 1 FROM applications WHERE id = :id AND organization_id = :organizationId)")
                    .param("id", definition.applicationId())
                    .param("organizationId", organizationId)
                    .query(Boolean.class)
                    .single();
            if (!exists) {
                throw ApiException.notFound("Application");
            }
        }
        boolean duplicate = jdbc.sql("""
                        SELECT EXISTS (SELECT 1 FROM access_policies
                            WHERE organization_id = :organizationId AND lower(name) = lower(:name)
                              AND id IS DISTINCT FROM cast(:id AS uuid))
                        """)
                .param("organizationId", organizationId)
                .param("name", definition.name().trim())
                .param("id", id)
                .query(Boolean.class)
                .single();
        if (duplicate) {
            throw ApiException.conflict("An access policy with this name already exists");
        }
    }

    private List<PolicyView> query(String condition, UUID id) {
        return jdbc.sql("""
                        SELECT p.*, p.conditions::text AS conditions_text, a.name AS application_name
                        FROM access_policies p LEFT JOIN applications a ON a.id = p.application_id
                        WHERE p.organization_id = :organizationId AND\s""" + condition + " ORDER BY lower(p.name)")
                .param("organizationId", CurrentAccess.require().organizationId())
                .param("id", id)
                .query((rs, n) -> new PolicyView(
                        rs.getObject("id", UUID.class),
                        rs.getString("name"),
                        rs.getString("description"),
                        Effect.valueOf(rs.getString("effect")),
                        rs.getObject("application_id", UUID.class),
                        rs.getString("application_name"),
                        PgArrays.strings(rs, "actions"),
                        json.readValue(rs.getString("conditions_text"), JSON_OBJECT),
                        rs.getBoolean("enabled"),
                        Times.instant(rs, "created_at"),
                        Times.instant(rs, "updated_at"),
                        rs.getLong("version")))
                .list();
    }
}
