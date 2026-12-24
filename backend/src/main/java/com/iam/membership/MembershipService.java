package com.iam.membership;

import com.iam.authorization.role.RoleAssignments;
import com.iam.common.tenancy.SystemTransactional;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Links people to organizations. */
@Service
public class MembershipService {

    private final MembershipRepository memberships;
    private final RoleAssignments assignments;
    private final JdbcClient jdbc;

    public MembershipService(MembershipRepository memberships, RoleAssignments assignments, JdbcClient jdbc) {
        this.memberships = memberships;
        this.assignments = assignments;
        this.jdbc = jdbc;
    }

    /** An organization someone can sign in to. */
    public record Affiliation(UUID organizationId, String name, String slug, UUID membershipId, Instant lastLoginAt) {}

    @Transactional(propagation = Propagation.MANDATORY)
    public Membership add(UUID organizationId, UUID userId, Collection<UUID> roleIds, UUID grantedBy) {
        Membership membership = memberships.saveAndFlush(new Membership(organizationId, userId));
        assignments.grantInitial(organizationId, membership.getId(), roleIds, grantedBy);
        return membership;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Membership addWithBuiltInRole(UUID organizationId, UUID userId, String roleKey) {
        return add(organizationId, userId, List.of(assignments.builtInRoleId(roleKey)), userId);
    }

    @SystemTransactional(readOnly = true)
    public Optional<Membership> find(UUID organizationId, UUID userId) {
        return memberships.findByOrganizationIdAndUserId(organizationId, userId);
    }

    /** Active memberships in active organizations, most recently used first. */
    @SystemTransactional(readOnly = true)
    public List<Affiliation> affiliations(UUID userId) {
        return jdbc.sql("""
                        SELECT o.id AS organization_id, o.name, o.slug, m.id AS membership_id, m.last_login_at
                        FROM organization_memberships m
                        JOIN organizations o ON o.id = m.organization_id AND o.status = 'ACTIVE'
                        WHERE m.user_id = :userId AND m.status = 'ACTIVE'
                        ORDER BY m.last_login_at DESC NULLS LAST, m.created_at
                        """).param("userId", userId).query(Affiliation.class).list();
    }
}
