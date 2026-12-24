package com.iam.session;

import com.iam.audit.AuditEvent;
import com.iam.audit.AuditEventType;
import com.iam.audit.AuditService;
import com.iam.common.error.ApiException;
import com.iam.common.security.AccessContext;
import com.iam.common.security.CurrentAccess;
import com.iam.common.tenancy.SystemTransactional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Pairs each revocation with its audit event in one transaction. */
@Service
class SessionAdministration {

    private static final String TARGET = "SESSION";

    private final SessionService sessions;
    private final AuditService audit;

    SessionAdministration(SessionService sessions, AuditService audit) {
        this.sessions = sessions;
        this.audit = audit;
    }

    @Transactional
    public void revokeOwn(UUID id) {
        AccessContext access = CurrentAccess.requireUser();
        if (!sessions.revokeOwn(access.actorId(), id, RevocationReason.REVOKED_BY_USER)) {
            throw ApiException.notFound("Session");
        }
        audit.record(AuditEvent.of(AuditEventType.SESSION_REVOKED).target(TARGET, id, access.actorLabel()));
    }

    @SystemTransactional
    public int revokeOthers() {
        AccessContext access = CurrentAccess.requireUser();
        int revoked = sessions.revokeUser(
                access.actorId(), access.sessionId(), RevocationReason.REVOKED_BY_USER, access.actorId());
        audit.record(AuditEvent.of(AuditEventType.SESSIONS_REVOKED)
                .target("USER", access.actorId(), access.actorLabel())
                .with("count", revoked));
        return revoked;
    }

    @Transactional
    public void revoke(UUID id) {
        AccessContext access = CurrentAccess.require();
        UUID userId = sessions.revokeInOrganization(access.organizationId(), id, access.actorId());
        if (userId == null) {
            throw ApiException.notFound("Session");
        }
        audit.record(AuditEvent.of(AuditEventType.SESSION_REVOKED)
                .target(TARGET, id, null)
                .with("userId", userId));
    }

    @Transactional
    public int revokeAllOfMember(UUID userId) {
        AccessContext access = CurrentAccess.require();
        int revoked = sessions.revokeMember(
                access.organizationId(), userId, RevocationReason.REVOKED_BY_ADMIN, access.actorId());
        audit.record(AuditEvent.of(AuditEventType.SESSIONS_REVOKED)
                .target("USER", userId, null)
                .with("count", revoked));
        return revoked;
    }
}
