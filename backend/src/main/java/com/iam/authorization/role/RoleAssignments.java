package com.iam.authorization.role;

import com.iam.audit.AuditEvent;
import com.iam.audit.AuditEventType;
import com.iam.audit.AuditService;
import com.iam.authorization.AuthorizationService;
import com.iam.authorization.AuthorizationVersion;
import com.iam.authorization.Permissions;
import com.iam.common.error.ApiException;
import com.iam.common.security.AccessContext;
import com.iam.common.security.CurrentAccess;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Decides who holds which role, and keeps every organization with at least one active owner. */
@Service
public class RoleAssignments {

    private final RoleRepository roles;
    private final RolePermissions rolePermissions;
    private final AuthorizationService authorization;
    private final AuthorizationVersion version;
    private final AuditService audit;
    private final JdbcClient jdbc;

    public RoleAssignments(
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

    /** The member whose access is about to change. */
    public record Subject(UUID membershipId, UUID userId, String email) {}

    /** Sets the complete list of roles a member holds, across the organization and its applications. */
    @Transactional
    public void replace(Subject subject, Set<UUID> desired) {
        AccessContext access = CurrentAccess.require();
        UUID organizationId = access.organizationId();
        if (subject.userId().equals(access.actorId())) {
            throw authorization.denied(
                    access, Permissions.ROLES_ASSIGN, subject.userId().toString(), "self_assignment");
        }
        // Taking the row lock on the organization first serialises concurrent changes, so two owners cannot
        // demote each other at the same moment.
        version.bump(organizationId);
        Set<UUID> current = held(subject.membershipId());
        Set<UUID> changed = new HashSet<>(current);
        changed.addAll(desired);
        Set<UUID> unchanged = new HashSet<>(current);
        unchanged.retainAll(desired);
        changed.removeAll(unchanged);
        if (changed.isEmpty()) {
            return;
        }
        List<Role> affected = requireAssignable(changed, organizationId);
        List<Role> removed =
                affected.stream().filter(role -> current.contains(role.getId())).toList();
        List<Role> added =
                affected.stream().filter(role -> desired.contains(role.getId())).toList();
        if (removed.stream().anyMatch(RoleAssignments::isOwnerRole)) {
            requireAnotherOwner(organizationId, subject.membershipId());
        }
        jdbc.sql("DELETE FROM user_roles WHERE membership_id = :membershipId AND role_id = ANY (:roleIds)")
                .param("membershipId", subject.membershipId())
                .param("roleIds", removed.stream().map(Role::getId).toArray(UUID[]::new))
                .update();
        insert(
                organizationId,
                subject.membershipId(),
                added.stream().map(Role::getId).toList(),
                access.actorId());
        audit.record(AuditEvent.of(AuditEventType.USER_ROLES_CHANGED)
                .target("USER", subject.userId(), subject.email())
                .with("added", added.stream().map(Role::getKey).toList())
                .with("removed", removed.stream().map(Role::getKey).toList()));
    }

    /**
     * Checks that the caller may hand out these roles, whether directly or through an invitation.
     *
     * @return the roles, all visible to the organization
     */
    @Transactional(readOnly = true)
    public List<Role> requireAssignable(Collection<UUID> roleIds, UUID organizationId) {
        if (roleIds.isEmpty()) {
            return List.of();
        }
        List<Role> found = roles.findAllVisible(roleIds, organizationId);
        if (found.size() != new HashSet<>(roleIds).size()) {
            throw ApiException.notFound("Role");
        }
        if (found.stream().anyMatch(RoleAssignments::isOwnerRole)) {
            authorization.requireOwner();
        }
        authorization.requireGrantable(rolePermissions.effective(found.stream()
                .filter(role -> role.getApplicationId() == null)
                .map(Role::getId)
                .toList()));
        return found;
    }

    /** Gives a brand-new membership its first roles, once whoever is responsible has already been checked. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void grantInitial(UUID organizationId, UUID membershipId, Collection<UUID> roleIds, UUID grantedBy) {
        insert(organizationId, membershipId, roleIds, grantedBy);
        version.bump(organizationId);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public UUID builtInRoleId(String key) {
        return roles.findByKeyAndOrganizationIdIsNull(key).orElseThrow().getId();
    }

    /**
     * Stops someone from disabling, removing or otherwise overriding a person who has more access than they do.
     */
    @Transactional(readOnly = true)
    public void requireAuthorityOver(UUID membershipId) {
        List<Role> held = roles.findAllById(held(membershipId));
        if (held.stream().anyMatch(RoleAssignments::isOwnerRole)) {
            authorization.requireOwner();
        }
        authorization.requireGrantable(
                rolePermissions.effective(held.stream().map(Role::getId).toList()));
    }

    /** Call inside a transaction that has already bumped the authorization version, which holds the needed lock. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void requireNotLastOwner(UUID organizationId, UUID membershipId) {
        boolean owner = roles.findAllById(held(membershipId)).stream().anyMatch(RoleAssignments::isOwnerRole);
        if (owner) {
            requireAnotherOwner(organizationId, membershipId);
        }
    }

    private void requireAnotherOwner(UUID organizationId, UUID membershipId) {
        boolean another = jdbc.sql("""
                        SELECT EXISTS (
                            SELECT 1 FROM user_roles ur
                            JOIN roles r ON r.id = ur.role_id AND r.organization_id IS NULL AND r.key = 'OWNER'
                            JOIN organization_memberships m ON m.id = ur.membership_id AND m.status = 'ACTIVE'
                            JOIN users u ON u.id = m.user_id AND u.status = 'ACTIVE'
                            WHERE ur.organization_id = :organizationId AND ur.membership_id <> :membershipId)
                        """)
                .param("organizationId", organizationId)
                .param("membershipId", membershipId)
                .query(Boolean.class)
                .single();
        if (!another) {
            throw ApiException.conflict("An organization needs at least one active owner");
        }
    }

    private Set<UUID> held(UUID membershipId) {
        return jdbc
                .sql("SELECT role_id FROM user_roles WHERE membership_id = :id")
                .param("id", membershipId)
                .query(UUID.class)
                .stream()
                .collect(Collectors.toSet());
    }

    private void insert(UUID organizationId, UUID membershipId, Collection<UUID> roleIds, UUID grantedBy) {
        if (roleIds.isEmpty()) {
            return;
        }
        jdbc.sql("""
                        INSERT INTO user_roles (membership_id, role_id, organization_id, granted_by)
                        SELECT :membershipId, role_id, :organizationId, :grantedBy
                        FROM unnest(:roleIds) AS role_id
                        ON CONFLICT DO NOTHING
                        """)
                .param("membershipId", membershipId)
                .param("organizationId", organizationId)
                .param("grantedBy", grantedBy)
                .param("roleIds", roleIds.toArray(UUID[]::new))
                .update();
    }

    private static boolean isOwnerRole(Role role) {
        return role.isBuiltIn() && AccessContext.OWNER_ROLE.equals(role.getKey());
    }
}
