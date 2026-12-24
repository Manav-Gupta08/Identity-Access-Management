package com.iam.membership;

import com.iam.audit.AuditEvent;
import com.iam.audit.AuditEventType;
import com.iam.audit.AuditService;
import com.iam.common.security.AccessContext;
import com.iam.common.security.ActorType;
import com.iam.common.tenancy.SystemTransactional;
import com.iam.session.RevocationReason;
import com.iam.session.SessionService;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Suspends members who have not signed in for longer than their organization allows. Owners are spared, so an
 * organization can never lock itself out by being quiet. Any edit to a membership, including reactivation, restarts
 * the clock.
 */
@Component
public class DormantMembers {

    private final JdbcClient jdbc;
    private final SessionService sessions;
    private final AuditService audit;

    DormantMembers(JdbcClient jdbc, SessionService sessions, AuditService audit) {
        this.jdbc = jdbc;
        this.sessions = sessions;
        this.audit = audit;
    }

    private record Suspended(UUID organizationId, UUID userId, String email) {}

    @SystemTransactional
    public int suspend() {
        List<Suspended> suspended = jdbc.sql("""
                        UPDATE organization_memberships m
                        SET status = 'SUSPENDED', updated_at = now(), version = m.version + 1
                        FROM security_policies p, users u
                        WHERE p.organization_id = m.organization_id AND u.id = m.user_id AND m.status = 'ACTIVE'
                          AND greatest(m.last_login_at, m.created_at, m.updated_at)
                              < now() - make_interval(days => p.inactive_user_suspend_days)
                          AND NOT EXISTS (SELECT 1 FROM user_roles ur JOIN roles r ON r.id = ur.role_id
                                          WHERE ur.membership_id = m.id AND r.key = :owner)
                        RETURNING m.organization_id, m.user_id, u.email
                        """)
                .param("owner", AccessContext.OWNER_ROLE)
                .query(Suspended.class)
                .list();
        for (Suspended member : suspended) {
            sessions.revokeMember(member.organizationId(), member.userId(), RevocationReason.ACCOUNT_DISABLED, null);
            audit.record(AuditEvent.of(AuditEventType.USER_AUTO_SUSPENDED)
                    .organization(member.organizationId())
                    .actor(ActorType.SYSTEM, null, "Inactivity policy")
                    .target("USER", member.userId(), member.email()));
        }
        return suspended.size();
    }
}
