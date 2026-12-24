package com.iam.application;

import com.iam.authorization.engine.ApplicationAccessRequest;
import com.iam.authorization.engine.PolicyEngine;
import com.iam.authorization.engine.PolicyEngine.Outcome;
import com.iam.authorization.engine.PolicyRepository;
import com.iam.common.persistence.PgArrays;
import com.iam.common.tenancy.SystemTransactional;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * Decides whether a person may use an application. Every sign-in and every token issued to that application asks here,
 * so a suspended member or a changed policy takes effect at the next token refresh at the latest.
 */
@Service
public class ApplicationAccess {

    private static final TypeReference<Map<String, Object>> JSON_OBJECT = new TypeReference<>() {};

    private static final String FACTS = """
            SELECT o.id AS organization_id, o.slug, o.status = 'ACTIVE' AS organization_active, o.authz_version,
                   u.id AS user_id, u.email, u.display_name, u.status = 'ACTIVE' AS account_active,
                   coalesce(m.status = 'ACTIVE', false) AS membership_active, m.job_title, m.department,
                   coalesce(m.attributes, '{}')::text AS attributes,
                   a.id AS application_id, a.name AS application_name, a.type AS application_type, a.launch_url,
                   a.description, a.status = 'ACTIVE' AS application_enabled, a.assignment_required,
                   a.required_assurance_level, a.allowed_auth_methods,
                   ARRAY(SELECT key FROM held WHERE application_id IS NULL ORDER BY key)::text[] AS organization_roles,
                   ARRAY(SELECT key FROM held WHERE application_id = a.id ORDER BY key)::text[] AS application_roles,
                   ARRAY(SELECT DISTINCT p.key FROM held h JOIN role_permissions rp ON rp.role_id = h.id
                         JOIN permissions p ON p.id = rp.permission_id
                         WHERE p.application_id = a.id ORDER BY p.key)::text[] AS application_permissions
            FROM applications a
            JOIN organizations o ON o.id = a.organization_id
            JOIN users u ON u.id = :userId
            LEFT JOIN organization_memberships m ON m.organization_id = a.organization_id AND m.user_id = u.id
            """;

    /** Roles the user holds in the organization that owns the application, following inheritance. */
    private static final String HELD = """
            WITH RECURSIVE held AS (
                SELECT r.id, r.key, r.application_id, r.parent_role_id
                FROM organization_memberships m
                JOIN user_roles ur ON ur.membership_id = m.id
                JOIN roles r ON r.id = ur.role_id
                WHERE m.user_id = :userId AND m.organization_id = :organizationId
                UNION
                SELECT p.id, p.key, p.application_id, p.parent_role_id FROM held h JOIN roles p ON p.id = h.parent_role_id
            )
            """;

    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final PolicyRepository policies;

    public ApplicationAccess(JdbcClient jdbc, JsonMapper json, PolicyRepository policies) {
        this.jdbc = jdbc;
        this.json = json;
        this.policies = policies;
    }

    /** Current facts about one person and one application. */
    public record Facts(
            UUID organizationId,
            String organizationSlug,
            boolean organizationActive,
            long authzVersion,
            UUID userId,
            String email,
            String displayName,
            boolean accountActive,
            boolean membershipActive,
            String jobTitle,
            String department,
            Map<String, Object> attributes,
            UUID applicationId,
            String applicationName,
            String applicationDescription,
            String applicationType,
            String launchUrl,
            boolean applicationEnabled,
            boolean assignmentRequired,
            int requiredAssuranceLevel,
            Set<String> allowedAuthMethods,
            Set<String> organizationRoles,
            Set<String> applicationRoles,
            Set<String> applicationPermissions) {}

    /** How and from where the person is signed in. */
    public record Circumstances(int assuranceLevel, Set<String> authMethods, String ipAddress, Instant at) {}

    @SystemTransactional(readOnly = true)
    public Optional<Facts> facts(UUID organizationId, UUID applicationId, UUID userId) {
        return jdbc.sql(HELD + FACTS + " WHERE a.id = :applicationId AND a.organization_id = :organizationId")
                .param("userId", userId)
                .param("organizationId", organizationId)
                .param("applicationId", applicationId)
                .query((rs, n) -> map(rs))
                .optional();
    }

    /** The same facts for every user-facing application of an organization, in one query. */
    @SystemTransactional(readOnly = true)
    public List<Facts> factsForAll(UUID organizationId, UUID userId) {
        return jdbc.sql(HELD + FACTS
                        + " WHERE a.organization_id = :organizationId AND a.type <> 'MACHINE' ORDER BY lower(a.name)")
                .param("userId", userId)
                .param("organizationId", organizationId)
                .query((rs, n) -> map(rs))
                .list();
    }

    public Outcome evaluate(Facts facts, Circumstances circumstances) {
        return PolicyEngine.evaluateApplicationAccess(
                new ApplicationAccessRequest(
                        facts.organizationId(),
                        facts.organizationSlug(),
                        facts.organizationActive(),
                        facts.userId(),
                        facts.email(),
                        facts.accountActive(),
                        facts.membershipActive(),
                        facts.jobTitle(),
                        facts.department(),
                        facts.attributes(),
                        facts.organizationRoles(),
                        facts.applicationId(),
                        facts.applicationName(),
                        facts.applicationType(),
                        facts.applicationEnabled(),
                        facts.assignmentRequired(),
                        facts.applicationRoles(),
                        facts.requiredAssuranceLevel(),
                        facts.allowedAuthMethods(),
                        circumstances.assuranceLevel(),
                        circumstances.authMethods(),
                        circumstances.ipAddress(),
                        circumstances.at()),
                policies.enabledPolicies(facts.organizationId(), facts.authzVersion()));
    }

    private Facts map(ResultSet rs) throws SQLException {
        return new Facts(
                rs.getObject("organization_id", UUID.class),
                rs.getString("slug"),
                rs.getBoolean("organization_active"),
                rs.getLong("authz_version"),
                rs.getObject("user_id", UUID.class),
                rs.getString("email"),
                rs.getString("display_name"),
                rs.getBoolean("account_active"),
                rs.getBoolean("membership_active"),
                rs.getString("job_title"),
                rs.getString("department"),
                json.readValue(rs.getString("attributes"), JSON_OBJECT),
                rs.getObject("application_id", UUID.class),
                rs.getString("application_name"),
                rs.getString("description"),
                rs.getString("application_type"),
                rs.getString("launch_url"),
                rs.getBoolean("application_enabled"),
                rs.getBoolean("assignment_required"),
                rs.getInt("required_assurance_level"),
                Set.copyOf(PgArrays.strings(rs, "allowed_auth_methods")),
                PgArrays.stringSet(rs, "organization_roles"),
                PgArrays.stringSet(rs, "application_roles"),
                PgArrays.stringSet(rs, "application_permissions"));
    }
}
