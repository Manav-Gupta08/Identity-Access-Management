package com.iam.identity;

import com.iam.audit.AuditEvent;
import com.iam.audit.AuditEventType;
import com.iam.audit.AuditService;
import com.iam.common.error.ApiException;
import com.iam.common.error.ErrorCode;
import com.iam.common.security.CurrentAccess;
import com.iam.common.tenancy.SystemTransactional;
import com.iam.notification.Notifications;
import java.time.Clock;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/** Moves an account to another address once its owner has shown that they receive mail there. */
@Service
class EmailChange {

    private final UserAccountRepository users;
    private final SingleUseTokens tokens;
    private final Notifications notifications;
    private final AccountEvents events;
    private final AuditService audit;
    private final JdbcClient jdbc;
    private final Clock clock;

    EmailChange(
            UserAccountRepository users,
            SingleUseTokens tokens,
            Notifications notifications,
            AccountEvents events,
            AuditService audit,
            JdbcClient jdbc,
            Clock clock) {
        this.users = users;
        this.tokens = tokens;
        this.notifications = notifications;
        this.events = events;
        this.audit = audit;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /**
     * Mails a link to the new address. If that already has an account, its owner is told instead; the caller cannot see
     * the difference, so this does not reveal who is registered.
     */
    @SystemTransactional
    public void request(String newEmail) {
        UserAccount account =
                users.findById(CurrentAccess.requireUser().actorId()).orElseThrow();
        String email = UserAccount.normalizeEmail(newEmail);
        if (email.equals(account.getEmail())) {
            throw ApiException.invalid("email", "This is your address already");
        }
        requireAccepted(account.getId(), email);
        String token = tokens.issueEmailChange(account.getId(), email);
        users.findByEmail(email)
                .ifPresentOrElse(
                        other -> notifications.accountExists(other.getEmail(), other.getDisplayName()),
                        () -> notifications.confirmNewEmail(email, account.getDisplayName(), token));
        audit.record(AuditEvent.of(AuditEventType.EMAIL_CHANGE_REQUESTED)
                .target("USER", account.getId(), account.getEmail()));
    }

    /** Whoever holds the link reads mail at the new address, so what was not said before may be said now. */
    void complete(UserAccount account, String newEmail) {
        requireAccepted(account.getId(), newEmail);
        if (users.findByEmail(newEmail).isPresent()) {
            throw ApiException.conflict("Another account uses this address by now");
        }
        String previous = account.getEmail();
        account.changeEmail(newEmail, clock.instant());
        users.saveAndFlush(account);
        tokens.cancelAll(account.getId());
        notifications.emailChanged(previous, account.getDisplayName());
        events.record(account, AuditEventType.EMAIL_CHANGED);
    }

    /** Organizations that admit only certain domains must not find members at others. */
    private void requireAccepted(UUID userId, String email) {
        jdbc.sql("""
                        SELECT o.name FROM organization_memberships m
                        JOIN organizations o ON o.id = m.organization_id
                        JOIN security_policies p ON p.organization_id = m.organization_id
                        WHERE m.user_id = :userId AND m.status <> 'DEACTIVATED'
                          AND cardinality(p.allowed_email_domains) > 0 AND :domain <> ALL (p.allowed_email_domains)
                        ORDER BY o.name LIMIT 1
                        """)
                .param("userId", userId)
                .param("domain", email.substring(email.lastIndexOf('@') + 1))
                .query(String.class)
                .optional()
                .ifPresent(organization -> {
                    throw new ApiException(
                            ErrorCode.POLICY_VIOLATION, organization + " does not allow addresses at this domain");
                });
    }
}
