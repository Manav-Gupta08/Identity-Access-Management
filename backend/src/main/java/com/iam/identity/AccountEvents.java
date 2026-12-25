package com.iam.identity;

import com.iam.audit.AuditEvent;
import com.iam.audit.AuditEventType;
import com.iam.audit.AuditService;
import com.iam.common.security.CurrentAccess;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Records what happens to an account as a whole, which matters to every organization that relies on it. */
@Component
class AccountEvents {

    private final AuditService audit;
    private final JdbcClient jdbc;

    AccountEvents(AuditService audit, JdbcClient jdbc) {
        this.audit = audit;
        this.jdbc = jdbc;
    }

    /** Must run in system scope to reach all of the person's organizations. */
    void record(UserAccount account, AuditEventType type) {
        jdbc.sql("SELECT organization_id FROM organization_memberships WHERE user_id = :userId AND status = 'ACTIVE'")
                .param("userId", account.getId())
                .query(UUID.class)
                .list()
                .forEach(organizationId -> {
                    AuditEvent event = AuditEvent.of(type).organization(organizationId);
                    if (CurrentAccess.find().isEmpty()) {
                        event.user(account.getId(), account.getEmail());
                    }
                    audit.record(event.target("USER", account.getId(), account.getEmail()));
                });
    }
}
