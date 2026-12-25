package com.iam.membership;

import com.iam.audit.AuditEvent;
import com.iam.audit.AuditEventType;
import com.iam.audit.AuditService;
import com.iam.authorization.role.RoleAssignments;
import com.iam.common.crypto.Hashing;
import com.iam.common.crypto.SecureTokens;
import com.iam.common.error.ApiException;
import com.iam.common.error.ErrorCode;
import com.iam.common.persistence.Ids;
import com.iam.common.persistence.PgArrays;
import com.iam.common.persistence.Times;
import com.iam.common.security.AccessContext;
import com.iam.common.security.CurrentAccess;
import com.iam.common.tenancy.SystemTransactional;
import com.iam.identity.UserAccount;
import com.iam.notification.Notifications;
import com.iam.organization.OrganizationService;
import com.iam.policy.SecurityPolicy;
import com.iam.policy.SecurityPolicyService;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Invites people by email. Whoever opens the link proves control of the address. */
@Service
public class InvitationService {

    private static final String TARGET = "INVITATION";

    private final JdbcClient jdbc;
    private final RoleAssignments assignments;
    private final MembershipService memberships;
    private final OrganizationService organizations;
    private final SecurityPolicyService policies;
    private final Notifications notifications;
    private final AuditService audit;
    private final Clock clock;

    public InvitationService(
            JdbcClient jdbc,
            RoleAssignments assignments,
            MembershipService memberships,
            OrganizationService organizations,
            SecurityPolicyService policies,
            Notifications notifications,
            AuditService audit,
            Clock clock) {
        this.jdbc = jdbc;
        this.assignments = assignments;
        this.memberships = memberships;
        this.organizations = organizations;
        this.policies = policies;
        this.notifications = notifications;
        this.audit = audit;
        this.clock = clock;
    }

    /** @param status PENDING, EXPIRED, ACCEPTED or REVOKED */
    public record InvitationView(
            UUID id,
            String email,
            String status,
            List<String> roles,
            String invitedBy,
            Instant expiresAt,
            Instant createdAt) {}

    public record Pending(
            UUID id, UUID organizationId, String organizationName, String organizationSlug, String email) {}

    @Transactional(readOnly = true)
    public List<InvitationView> list() {
        return query("TRUE", null);
    }

    @Transactional
    public InvitationView invite(String rawEmail, Set<UUID> roleIds) {
        AccessContext access = CurrentAccess.require();
        UUID organizationId = access.organizationId();
        String email = UserAccount.normalizeEmail(rawEmail);
        SecurityPolicy policy = policies.get(organizationId);
        if (!policy.acceptsEmail(email)) {
            throw new ApiException(
                    ErrorCode.POLICY_VIOLATION, "Organization policy does not allow invitations to this email domain");
        }
        assignments.requireAssignable(roleIds, organizationId);
        boolean member = jdbc.sql("""
                        SELECT EXISTS (SELECT 1 FROM organization_memberships m JOIN users u ON u.id = m.user_id
                                       WHERE m.organization_id = :organizationId AND u.email = :email)
                        """)
                .param("organizationId", organizationId)
                .param("email", email)
                .query(Boolean.class)
                .single();
        if (member) {
            throw ApiException.conflict("This person is already a member");
        }
        // A newer invitation replaces an older one, which also invalidates the older link.
        jdbc.sql("""
                        UPDATE invitations SET status = 'REVOKED', updated_at = now()
                        WHERE organization_id = :organizationId AND email = :email AND status = 'PENDING'
                        """)
                .param("organizationId", organizationId)
                .param("email", email)
                .update();
        UUID id = Ids.next();
        String token = SecureTokens.token();
        jdbc.sql("""
                        INSERT INTO invitations (id, organization_id, email, token_hash, invited_by, expires_at)
                        VALUES (:id, :organizationId, :email, :hash, :invitedBy, :expiresAt)
                        """)
                .param("id", id)
                .param("organizationId", organizationId)
                .param("email", email)
                .param("hash", Hashing.sha256(token))
                .param("invitedBy", access.isUser() ? access.actorId() : null)
                .param("expiresAt", Times.utc(clock.instant().plus(policy.invitationLifetime())))
                .update();
        if (!roleIds.isEmpty()) {
            jdbc.sql("INSERT INTO invitation_roles (invitation_id, role_id) SELECT :id, unnest(:roleIds)")
                    .param("id", id)
                    .param("roleIds", roleIds.toArray(UUID[]::new))
                    .update();
        }
        send(email, access, token);
        audit.record(AuditEvent.of(AuditEventType.INVITATION_SENT).target(TARGET, id, email));
        return query("i.id = :id", id).getFirst();
    }

    /** Issues a new link with a fresh lifetime; the previous link stops working. */
    @Transactional
    public InvitationView resend(UUID id) {
        AccessContext access = CurrentAccess.require();
        String token = SecureTokens.token();
        String email = jdbc.sql("""
                        UPDATE invitations SET token_hash = :hash, expires_at = :expiresAt, updated_at = now()
                        WHERE id = :id AND organization_id = :organizationId AND status = 'PENDING'
                        RETURNING email
                        """)
                .param("hash", Hashing.sha256(token))
                .param(
                        "expiresAt",
                        Times.utc(clock.instant()
                                .plus(policies.get(access.organizationId()).invitationLifetime())))
                .param("id", id)
                .param("organizationId", access.organizationId())
                .query(String.class)
                .optional()
                .orElseThrow(() -> ApiException.notFound("Pending invitation"));
        send(email, access, token);
        audit.record(AuditEvent.of(AuditEventType.INVITATION_SENT)
                .target(TARGET, id, email)
                .with("resent", true));
        return query("i.id = :id", id).getFirst();
    }

    @Transactional
    public void revoke(UUID id) {
        String email = jdbc.sql("""
                        UPDATE invitations SET status = 'REVOKED', updated_at = now()
                        WHERE id = :id AND organization_id = :organizationId AND status = 'PENDING'
                        RETURNING email
                        """)
                .param("id", id)
                .param("organizationId", CurrentAccess.require().organizationId())
                .query(String.class)
                .optional()
                .orElseThrow(() -> ApiException.notFound("Pending invitation"));
        audit.record(AuditEvent.of(AuditEventType.INVITATION_REVOKED).target(TARGET, id, email));
    }

    /** Resolves a link from an email, before anyone is signed in. */
    @SystemTransactional(readOnly = true)
    public Pending findPending(String token) {
        return jdbc.sql("""
                        SELECT i.id, i.organization_id, o.name AS organization_name, o.slug AS organization_slug, i.email
                        FROM invitations i JOIN organizations o ON o.id = i.organization_id AND o.status = 'ACTIVE'
                        WHERE i.token_hash = :hash AND i.status = 'PENDING' AND i.expires_at > now()
                        """)
                .param("hash", Hashing.sha256(token))
                .query(Pending.class)
                .optional()
                .orElseThrow(() -> new ApiException(ErrorCode.INVALID_TOKEN));
    }

    /** Joins the organization. The status update is what makes the link single-use under concurrency. */
    @SystemTransactional
    public void accept(Pending invitation, UserAccount account) {
        int claimed = jdbc.sql("""
                        UPDATE invitations SET status = 'ACCEPTED', accepted_at = now(), updated_at = now()
                        WHERE id = :id AND status = 'PENDING' AND expires_at > now()
                        """).param("id", invitation.id()).update();
        if (claimed == 0 || !invitation.email().equals(account.getEmail())) {
            throw new ApiException(ErrorCode.INVALID_TOKEN);
        }
        if (memberships.find(invitation.organizationId(), account.getId()).isPresent()) {
            throw ApiException.conflict("You already belong to this organization");
        }
        List<UUID> roleIds = jdbc.sql("SELECT role_id FROM invitation_roles WHERE invitation_id = :id")
                .param("id", invitation.id())
                .query(UUID.class)
                .list();
        UUID invitedBy = jdbc.sql("SELECT invited_by FROM invitations WHERE id = :id")
                .param("id", invitation.id())
                .query((rs, n) -> Optional.ofNullable(rs.getObject(1, UUID.class)))
                .single()
                .orElse(null);
        memberships.add(invitation.organizationId(), account.getId(), roleIds, invitedBy);
        audit.record(AuditEvent.of(AuditEventType.INVITATION_ACCEPTED)
                .organization(invitation.organizationId())
                .user(account.getId(), account.getEmail())
                .target(TARGET, invitation.id(), invitation.email()));
    }

    private void send(String email, AccessContext access, String token) {
        String organization =
                organizations.findById(access.organizationId()).orElseThrow().getName();
        String inviter = access.displayName() == null ? organization : access.displayName();
        notifications.invitation(email, organization, inviter, token);
    }

    private List<InvitationView> query(String condition, UUID id) {
        return jdbc.sql("""
                        SELECT i.id, i.email, u.display_name AS invited_by, i.expires_at, i.created_at,
                               CASE WHEN i.status = 'PENDING' AND i.expires_at <= now() THEN 'EXPIRED' ELSE i.status END AS status,
                               ARRAY(SELECT r.name FROM invitation_roles ir JOIN roles r ON r.id = ir.role_id
                                     WHERE ir.invitation_id = i.id ORDER BY r.name)::text[] AS roles
                        FROM invitations i LEFT JOIN users u ON u.id = i.invited_by
                        WHERE i.organization_id = :organizationId AND\s""" + condition + " ORDER BY i.created_at DESC LIMIT 200")
                .param("organizationId", CurrentAccess.require().organizationId())
                .param("id", id)
                .query((rs, n) -> new InvitationView(
                        rs.getObject("id", UUID.class),
                        rs.getString("email"),
                        rs.getString("status"),
                        PgArrays.strings(rs, "roles"),
                        rs.getString("invited_by"),
                        Times.instant(rs, "expires_at"),
                        Times.instant(rs, "created_at")))
                .list();
    }
}
