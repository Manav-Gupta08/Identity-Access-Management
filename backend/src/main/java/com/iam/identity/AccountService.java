package com.iam.identity;

import com.iam.audit.AuditEvent;
import com.iam.audit.AuditEventType;
import com.iam.audit.AuditService;
import com.iam.common.error.ApiException;
import com.iam.common.error.ErrorCode;
import com.iam.common.persistence.Ids;
import com.iam.common.security.AccessContext;
import com.iam.common.security.CurrentAccess;
import com.iam.common.security.RequiredAction;
import com.iam.common.tenancy.SystemTransactional;
import com.iam.identity.PasswordRules.Effective;
import com.iam.identity.SingleUseTokens.Purpose;
import com.iam.identity.SingleUseTokens.Redeemed;
import com.iam.notification.Notifications;
import com.iam.session.RevocationReason;
import com.iam.session.SessionService;
import java.time.Clock;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Owns global accounts and their passwords. */
@Service
public class AccountService {

    private final UserAccountRepository users;
    private final PasswordHasher hasher;
    private final PasswordRules rules;
    private final SingleUseTokens tokens;
    private final SessionService sessions;
    private final Notifications notifications;
    private final AuditService audit;
    private final JdbcClient jdbc;
    private final Clock clock;

    public AccountService(
            UserAccountRepository users,
            PasswordHasher hasher,
            PasswordRules rules,
            SingleUseTokens tokens,
            SessionService sessions,
            Notifications notifications,
            AuditService audit,
            JdbcClient jdbc,
            Clock clock) {
        this.users = users;
        this.hasher = hasher;
        this.rules = rules;
        this.tokens = tokens;
        this.sessions = sessions;
        this.notifications = notifications;
        this.audit = audit;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @SystemTransactional(readOnly = true)
    public Optional<UserAccount> findByEmail(String email) {
        return users.findByEmail(UserAccount.normalizeEmail(email));
    }

    @SystemTransactional(readOnly = true)
    public Optional<UserAccount> findById(UUID id) {
        return users.findById(id);
    }

    /** Verifies outside any transaction: hashing is slow and must not hold a database connection. */
    public boolean passwordMatches(UserAccount account, String password) {
        return hasher.matches(password, account == null ? null : account.getPasswordHash());
    }

    /** Rejects a weak password before any state is created for a new account. */
    public void checkNewPassword(String password, String email, String displayName) {
        rules.check(password, PasswordRules.defaults(), UserAccount.normalizeEmail(email), displayName);
    }

    /** Creates an account awaiting email verification. */
    @SystemTransactional
    public UserAccount register(String email, String displayName, String passwordHash) {
        UserAccount account = users.save(new UserAccount(email, displayName));
        storePassword(account, passwordHash);
        notifications.verifyEmail(
                account.getEmail(),
                account.getDisplayName(),
                tokens.issueVerification(account.getId(), account.getEmail()));
        return account;
    }

    /** Creates an account whose address was already proved by following an emailed link. */
    @SystemTransactional
    public UserAccount registerVerified(String email, String displayName, String passwordHash) {
        UserAccount account = new UserAccount(email, displayName);
        account.verifyEmail(clock.instant());
        users.save(account);
        storePassword(account, passwordHash);
        return account;
    }

    /** Creates an account without a password; the emailed activation link lets the owner choose one. */
    @SystemTransactional
    public UserAccount createForActivation(String email, String displayName) {
        return users.save(new UserAccount(email, displayName));
    }

    @SystemTransactional
    public void sendActivation(UserAccount account, String organizationName) {
        notifications.activateAccount(
                account.getEmail(),
                account.getDisplayName(),
                organizationName,
                tokens.issuePasswordToken(account.getId(), Purpose.ACTIVATION));
    }

    @SystemTransactional
    public void resendActivation(UUID userId, String organizationName) {
        UserAccount account = users.findById(userId).orElseThrow(() -> ApiException.notFound("Member"));
        sendActivation(account, organizationName);
        audit.record(AuditEvent.of(AuditEventType.PASSWORD_RESET_REQUESTED)
                .target("USER", userId, account.getEmail())
                .with("activation", true));
    }

    public String hash(String password) {
        return hasher.hash(password);
    }

    @SystemTransactional
    public void verifyEmail(String token) {
        UUID userId = tokens.redeemVerification(token).orElseThrow(() -> new ApiException(ErrorCode.INVALID_TOKEN));
        UserAccount account = users.findById(userId).orElseThrow();
        account.verifyEmail(clock.instant());
        recordForOrganizations(account, AuditEventType.EMAIL_VERIFIED);
    }

    /** Sends a new link if one is needed. The caller always reports success, whatever happened here. */
    @SystemTransactional
    public void resendVerification(String email) {
        users.findByEmail(UserAccount.normalizeEmail(email))
                .filter(account -> account.getStatus() == AccountStatus.PENDING_VERIFICATION)
                .filter(account -> account.getPasswordHash() != null)
                .ifPresent(account -> notifications.verifyEmail(
                        account.getEmail(),
                        account.getDisplayName(),
                        tokens.issueVerification(account.getId(), account.getEmail())));
    }

    /** Emails a reset link if the account can use one. The caller always reports success. */
    @SystemTransactional
    public void requestPasswordReset(String email) {
        users.findByEmail(UserAccount.normalizeEmail(email))
                .filter(account -> account.getStatus() == AccountStatus.ACTIVE)
                .ifPresent(this::sendReset);
    }

    @SystemTransactional
    public void sendPasswordReset(UUID userId) {
        users.findById(userId)
                .filter(account -> account.getStatus() == AccountStatus.ACTIVE)
                .ifPresent(this::sendReset);
    }

    private void sendReset(UserAccount account) {
        notifications.resetPassword(
                account.getEmail(),
                account.getDisplayName(),
                tokens.issuePasswordToken(account.getId(), Purpose.RESET));
        recordForOrganizations(account, AuditEventType.PASSWORD_RESET_REQUESTED);
    }

    /**
     * Sets a password from an emailed link and ends every session. It does not sign the person in, so a second factor
     * still stands between a compromised mailbox and the account.
     */
    @SystemTransactional
    public void resetPassword(String token, String newPassword) {
        Redeemed redeemed =
                tokens.redeemPasswordToken(token).orElseThrow(() -> new ApiException(ErrorCode.INVALID_TOKEN));
        UserAccount account = users.findById(redeemed.userId()).orElseThrow();
        if (account.getStatus() == AccountStatus.DISABLED) {
            throw new ApiException(ErrorCode.INVALID_TOKEN);
        }
        replacePassword(account, newPassword);
        account.verifyEmail(clock.instant());
        sessions.revokeUser(account.getId(), null, RevocationReason.PASSWORD_CHANGED, account.getId());
        jdbc.sql("UPDATE users SET failed_login_count = 0, locked_until = NULL WHERE id = :id")
                .param("id", account.getId())
                .update();
        if (redeemed.purpose() == Purpose.RESET) {
            notifications.passwordChanged(account.getEmail(), account.getDisplayName());
            recordForOrganizations(account, AuditEventType.PASSWORD_RESET_COMPLETED);
        }
    }

    /** Changes the caller's own password, keeping only the session that made the change. */
    @SystemTransactional
    public void changePassword(String currentPassword, String newPassword) {
        AccessContext access = CurrentAccess.requireUser();
        UserAccount account = users.findById(access.actorId()).orElseThrow();
        if (!hasher.matches(currentPassword, account.getPasswordHash())) {
            throw new ApiException(ErrorCode.INVALID_CREDENTIALS, "Your current password is incorrect");
        }
        replacePassword(account, newPassword);
        sessions.revokeUser(account.getId(), access.sessionId(), RevocationReason.PASSWORD_CHANGED, account.getId());
        sessions.completeAction(access.sessionId(), RequiredAction.CHANGE_PASSWORD);
        notifications.passwordChanged(account.getEmail(), account.getDisplayName());
        audit.record(
                AuditEvent.of(AuditEventType.PASSWORD_CHANGED).target("USER", account.getId(), account.getEmail()));
    }

    private void replacePassword(UserAccount account, String newPassword) {
        Effective effective = rules.effectiveFor(account.getId());
        rules.check(newPassword, effective, account.getEmail(), account.getDisplayName());
        rules.checkHistory(account.getId(), newPassword, effective);
        storePassword(account, hasher.hash(newPassword));
        tokens.cancelPasswordTokens(account.getId());
        jdbc.sql("UPDATE organization_memberships SET password_change_required = false WHERE user_id = :userId")
                .param("userId", account.getId())
                .update();
    }

    private void storePassword(UserAccount account, String hash) {
        account.changePassword(hash, clock.instant());
        users.saveAndFlush(account);
        jdbc.sql("INSERT INTO password_history (id, user_id, password_hash) VALUES (:id, :userId, :hash)")
                .param("id", Ids.next())
                .param("userId", account.getId())
                .param("hash", hash)
                .update();
    }

    /** Moves an old hash to the current parameters while the plaintext is at hand. */
    @SystemTransactional
    public void rehashIfNeeded(UUID userId, String password) {
        users.findById(userId)
                .filter(account -> hasher.needsRehash(account.getPasswordHash()))
                .ifPresent(account -> account.rehash(hasher.hash(password)));
    }

    @Transactional
    public UserAccount rename(String displayName) {
        AccessContext access = CurrentAccess.requireUser();
        UserAccount account = users.findById(access.actorId()).orElseThrow();
        account.rename(displayName);
        audit.record(AuditEvent.of(AuditEventType.PROFILE_UPDATED).target("USER", account.getId(), account.getEmail()));
        return account;
    }

    /** Whether an organization is the only one a person actively belongs to. */
    @SystemTransactional(readOnly = true)
    public boolean belongsOnlyTo(UUID userId, UUID organizationId) {
        return jdbc.sql("""
                        SELECT NOT EXISTS (SELECT 1 FROM organization_memberships
                            WHERE user_id = :userId AND organization_id <> :organizationId AND status <> 'DEACTIVATED')
                        """)
                .param("userId", userId)
                .param("organizationId", organizationId)
                .query(Boolean.class)
                .single();
    }

    @SystemTransactional
    public int purgeTokens() {
        return tokens.purge();
    }

    /** Account-wide events matter to every organization that relies on the account. */
    private void recordForOrganizations(UserAccount account, AuditEventType type) {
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
