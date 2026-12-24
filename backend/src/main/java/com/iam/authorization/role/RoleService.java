package com.iam.authorization.role;

import com.iam.audit.AuditEvent;
import com.iam.audit.AuditEventType;
import com.iam.audit.AuditService;
import com.iam.authorization.AuthorizationService;
import com.iam.authorization.AuthorizationVersion;
import com.iam.common.error.ApiException;
import com.iam.common.persistence.PgArrays;
import com.iam.common.security.AccessContext;
import com.iam.common.security.CurrentAccess;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Manages an organization's own roles. */
@Service
public class RoleService {

    private static final Set<String> RESERVED = Set.of("OWNER", "ADMIN", "SECURITY_ANALYST", "MEMBER", "VIEWER");

    private final RoleRepository roles;
    private final RolePermissions rolePermissions;
    private final AuthorizationService authorization;
    private final AuthorizationVersion version;
    private final AuditService audit;
    private final JdbcClient jdbc;

    public RoleService(
            RoleRepository roles,
            RolePermissions rolePermissions,
            AuthorizationService authorization,
            AuthorizationVersion version,
            AuditService audit,
            JdbcClient jdbc) {
        this.roles = roles;
        this.rolePermissions = rolePermissions;
        this.authorization = authorization;
        this.version = version;
        this.audit = audit;
        this.jdbc = jdbc;
    }

    public record Definition(
            UUID applicationId,
            String key,
            String name,
            String description,
            UUID parentRoleId,
            Set<String> permissions) {}

    public record PermissionView(String key, String description, String category) {}

    public record RoleMember(UUID userId, String email, String displayName, String status) {}

    @Transactional(readOnly = true)
    public List<RoleView> list(UUID applicationId) {
        return query("r.application_id IS NOT DISTINCT FROM cast(:filter AS uuid)", applicationId);
    }

    @Transactional(readOnly = true)
    public RoleView get(UUID id) {
        return query("r.id = :filter", id).stream().findFirst().orElseThrow(() -> ApiException.notFound("Role"));
    }

    @Transactional(readOnly = true)
    public List<PermissionView> permissions(UUID applicationId) {
        return jdbc.sql("""
                        SELECT key, description, category FROM permissions
                        WHERE application_id IS NOT DISTINCT FROM cast(:applicationId AS uuid)
                        ORDER BY category, key
                        """)
                .param("applicationId", applicationId)
                .query(PermissionView.class)
                .list();
    }

    @Transactional(readOnly = true)
    public List<RoleMember> members(UUID roleId) {
        UUID organizationId = CurrentAccess.require().organizationId();
        visible(roleId, organizationId);
        return jdbc.sql("""
                        SELECT u.id AS user_id, u.email, u.display_name, m.status
                        FROM user_roles ur
                        JOIN organization_memberships m ON m.id = ur.membership_id
                        JOIN users u ON u.id = m.user_id
                        WHERE ur.role_id = :roleId AND ur.organization_id = :organizationId
                        ORDER BY u.display_name LIMIT 500
                        """)
                .param("roleId", roleId)
                .param("organizationId", organizationId)
                .query(RoleMember.class)
                .list();
    }

    @Transactional
    public RoleView create(Definition definition) {
        AccessContext access = CurrentAccess.require();
        requireApplication(definition.applicationId(), access.organizationId());
        if (definition.applicationId() == null && RESERVED.contains(definition.key())) {
            throw ApiException.conflict("'" + definition.key() + "' is a built-in role");
        }
        boolean taken = definition.applicationId() == null
                ? roles.existsByOrganizationIdAndApplicationIdIsNullAndKey(access.organizationId(), definition.key())
                : roles.existsByApplicationIdAndKey(definition.applicationId(), definition.key());
        if (taken) {
            throw ApiException.conflict("A role with the key '" + definition.key() + "' already exists");
        }
        Role role = new Role(
                access.organizationId(),
                definition.applicationId(),
                definition.key(),
                definition.name(),
                definition.description(),
                null);
        applyParent(role, definition.parentRoleId(), access.organizationId());
        roles.saveAndFlush(role);
        assignPermissions(role, definition.permissions());
        version.bump(access.organizationId());
        audit.record(AuditEvent.of(AuditEventType.ROLE_CREATED)
                .target("ROLE", role.getId(), role.getKey())
                .with("permissions", new TreeSet<>(definition.permissions())));
        return get(role.getId());
    }

    @Transactional
    public RoleView update(UUID id, Definition definition, long expectedVersion) {
        AccessContext access = CurrentAccess.require();
        Role role = editable(id, access.organizationId());
        if (role.getVersion() != expectedVersion) {
            throw new ObjectOptimisticLockingFailureException(Role.class, id);
        }
        Set<String> before = rolePermissions.direct(id);
        // Taking a permission away is as sensitive as granting it, so the caller must hold both sets.
        requireGrantable(role, before);
        role.update(definition.name(), definition.description(), role.getParentRoleId());
        applyParent(role, definition.parentRoleId(), access.organizationId());
        roles.saveAndFlush(role);
        assignPermissions(role, definition.permissions());
        version.bump(access.organizationId());
        audit.record(AuditEvent.of(AuditEventType.ROLE_UPDATED).target("ROLE", id, role.getKey()));
        if (!before.equals(definition.permissions())) {
            audit.record(AuditEvent.of(AuditEventType.ROLE_PERMISSIONS_CHANGED)
                    .target("ROLE", id, role.getKey())
                    .with("added", difference(definition.permissions(), before))
                    .with("removed", difference(before, definition.permissions())));
        }
        return get(id);
    }

    @Transactional
    public void delete(UUID id) {
        AccessContext access = CurrentAccess.require();
        Role role = editable(id, access.organizationId());
        requireGrantable(role, rolePermissions.effective(List.of(id)));
        RoleView view = get(id);
        if (view.memberCount() > 0) {
            throw ApiException.conflict("Remove this role from its " + view.memberCount() + " members first");
        }
        boolean hasChildren = jdbc.sql("SELECT EXISTS (SELECT 1 FROM roles WHERE parent_role_id = :id)")
                .param("id", id)
                .query(Boolean.class)
                .single();
        if (hasChildren) {
            throw ApiException.conflict("Other roles inherit from this one");
        }
        roles.delete(role);
        version.bump(access.organizationId());
        audit.record(AuditEvent.of(AuditEventType.ROLE_DELETED).target("ROLE", id, role.getKey()));
    }

    private void assignPermissions(Role role, Set<String> keys) {
        requireGrantable(role, keys);
        if (rolePermissions.replace(role.getId(), role.getApplicationId(), keys) != keys.size()) {
            throw ApiException.invalid("permissions", "contains a permission that does not exist");
        }
    }

    /** Application permissions mean nothing to the platform, so only platform permissions can escalate. */
    private void requireGrantable(Role role, Set<String> keys) {
        if (role.getApplicationId() == null) {
            authorization.requireGrantable(keys);
        }
    }

    private void applyParent(Role role, UUID parentId, UUID organizationId) {
        if (parentId == null) {
            role.update(role.getName(), role.getDescription(), null);
            return;
        }
        Role parent = visible(parentId, organizationId);
        if (!Objects.equals(parent.getApplicationId(), role.getApplicationId())) {
            throw ApiException.invalid("parentRoleId", "must belong to the same scope");
        }
        if (parent.isBuiltIn() && AccessContext.OWNER_ROLE.equals(parent.getKey())) {
            throw ApiException.invalid("parentRoleId", "ownership cannot be inherited");
        }
        if (parentId.equals(role.getId()) || rolePermissions.wouldCreateCycle(role.getId(), parentId)) {
            throw ApiException.invalid("parentRoleId", "would make the role inherit from itself");
        }
        requireGrantable(role, rolePermissions.effective(List.of(parentId)));
        role.update(role.getName(), role.getDescription(), parentId);
    }

    private Role editable(UUID id, UUID organizationId) {
        Role role = visible(id, organizationId);
        if (role.isBuiltIn()) {
            throw ApiException.conflict("Built-in roles cannot be changed");
        }
        return role;
    }

    private Role visible(UUID id, UUID organizationId) {
        return roles.findVisible(id, organizationId).orElseThrow(() -> ApiException.notFound("Role"));
    }

    private void requireApplication(UUID applicationId, UUID organizationId) {
        if (applicationId == null) {
            return;
        }
        boolean exists = jdbc.sql(
                        "SELECT EXISTS (SELECT 1 FROM applications WHERE id = :id AND organization_id = :organizationId)")
                .param("id", applicationId)
                .param("organizationId", organizationId)
                .query(Boolean.class)
                .single();
        if (!exists) {
            throw ApiException.notFound("Application");
        }
    }

    private static TreeSet<String> difference(Set<String> left, Set<String> right) {
        TreeSet<String> result = new TreeSet<>(left);
        result.removeAll(right);
        return result;
    }

    private List<RoleView> query(String condition, UUID filter) {
        return jdbc.sql("""
                        SELECT r.id, r.key, r.name, r.description, r.organization_id IS NULL AS built_in,
                               r.application_id, a.name AS application_name, r.parent_role_id,
                               parent.name AS parent_role_name, r.version,
                               ARRAY(SELECT p.key FROM role_permissions rp JOIN permissions p ON p.id = rp.permission_id
                                     WHERE rp.role_id = r.id ORDER BY p.key)::text[] AS permissions,
                               ARRAY(WITH RECURSIVE ancestors AS (
                                         SELECT x.id, x.parent_role_id FROM roles x WHERE x.id = r.parent_role_id
                                         UNION
                                         SELECT x.id, x.parent_role_id FROM ancestors c JOIN roles x ON x.id = c.parent_role_id)
                                     SELECT DISTINCT p.key FROM ancestors c
                                     JOIN role_permissions rp ON rp.role_id = c.id
                                     JOIN permissions p ON p.id = rp.permission_id ORDER BY p.key)::text[] AS inherited,
                               (SELECT count(*) FROM user_roles ur
                                WHERE ur.role_id = r.id AND ur.organization_id = :organizationId) AS member_count
                        FROM roles r
                        LEFT JOIN roles parent ON parent.id = r.parent_role_id
                        LEFT JOIN applications a ON a.id = r.application_id
                        WHERE (r.organization_id IS NULL OR r.organization_id = :organizationId) AND\s""" + condition + " ORDER BY r.organization_id NULLS FIRST, r.name")
                .param("organizationId", CurrentAccess.require().organizationId())
                .param("filter", filter)
                .query((rs, row) -> new RoleView(
                        rs.getObject("id", UUID.class),
                        rs.getString("key"),
                        rs.getString("name"),
                        rs.getString("description"),
                        rs.getBoolean("built_in"),
                        rs.getObject("application_id", UUID.class),
                        rs.getString("application_name"),
                        rs.getObject("parent_role_id", UUID.class),
                        rs.getString("parent_role_name"),
                        PgArrays.strings(rs, "permissions"),
                        PgArrays.strings(rs, "inherited"),
                        rs.getLong("member_count"),
                        rs.getLong("version")))
                .list();
    }
}
