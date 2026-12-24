package com.iam.mfa;

import com.iam.audit.AuditEvent;
import com.iam.audit.AuditEventType;
import com.iam.audit.AuditService;
import com.iam.common.error.ApiException;
import com.iam.common.error.ErrorCode;
import com.iam.common.security.AccessContext;
import com.iam.common.security.AuthMethod;
import com.iam.common.security.CurrentAccess;
import com.iam.common.security.RequiredAction;
import com.iam.common.tenancy.SystemTransactional;
import com.iam.identity.AccountService;
import com.iam.identity.UserAccount;
import com.iam.mfa.PasskeyStore.Passkey;
import com.iam.notification.Notifications;
import com.iam.session.IssuedSession;
import com.iam.session.RevocationReason;
import com.iam.session.SessionService;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

/** Enrollment, verification and removal of second factors. */
@Service
public class FactorService {

    private final TotpService totp;
    private final RecoveryCodes recoveryCodes;
    private final PasskeyService passkeys;
    private final PasskeyStore passkeyStore;
    private final AccountService accounts;
    private final SessionService sessions;
    private final Notifications notifications;
    private final AuditService audit;
    private final JdbcClient jdbc;

    FactorService(
            TotpService totp,
            RecoveryCodes recoveryCodes,
            PasskeyService passkeys,
            PasskeyStore passkeyStore,
            AccountService accounts,
            SessionService sessions,
            Notifications notifications,
            AuditService audit,
            JdbcClient jdbc) {
        this.totp = totp;
        this.recoveryCodes = recoveryCodes;
        this.passkeys = passkeys;
        this.passkeyStore = passkeyStore;
        this.accounts = accounts;
        this.sessions = sessions;
        this.notifications = notifications;
        this.audit = audit;
        this.jdbc = jdbc;
    }

    public record Overview(boolean totpEnabled, int recoveryCodesRemaining, List<Passkey> passkeys) {}

    /** @param recoveryCodes present only when the first factor was enrolled; shown once */
    public record Enrolled(IssuedSession session, List<String> recoveryCodes) {}

    @SystemTransactional(readOnly = true)
    public Overview overview(UUID userId) {
        return new Overview(hasTotp(userId), recoveryCodes.remaining(userId), passkeyStore.list(userId));
    }

    /** Second factors a user can answer a challenge with, strongest first. Empty when none is enrolled. */
    @SystemTransactional(readOnly = true)
    public Set<AuthMethod> available(UUID userId) {
        Set<AuthMethod> methods = EnumSet.noneOf(AuthMethod.class);
        if (!passkeyStore.list(userId).isEmpty()) {
            methods.add(AuthMethod.PASSKEY);
        }
        if (hasTotp(userId)) {
            methods.add(AuthMethod.TOTP);
        }
        if (!methods.isEmpty() && recoveryCodes.remaining(userId) > 0) {
            methods.add(AuthMethod.RECOVERY_CODE);
        }
        return methods;
    }

    /** Checks a typed code. Passkeys go through {@link PasskeyService}. */
    public boolean verifyCode(UUID userId, AuthMethod method, String code) {
        return switch (method) {
            case TOTP -> totp.verify(userId, code);
            case RECOVERY_CODE -> recoveryCodes.redeem(userId, code);
            case PASSWORD, PASSKEY -> false;
        };
    }

    public TotpService.Enrollment beginTotp() {
        AccessContext access = CurrentAccess.requireUser();
        return totp.begin(access.actorId(), access.actorLabel());
    }

    @SystemTransactional
    public Enrolled confirmTotp(String code) {
        AccessContext access = CurrentAccess.requireUser();
        if (!totp.activate(access.actorId(), code)) {
            throw new ApiException(ErrorCode.INVALID_CODE);
        }
        audit.record(AuditEvent.of(AuditEventType.MFA_ENROLLED)
                .target("USER", access.actorId(), access.actorLabel())
                .with("method", "TOTP"));
        return completeEnrollment(access, AuthMethod.TOTP, "An authenticator app was added to your account.");
    }

    public JsonNode beginPasskey() {
        AccessContext access = CurrentAccess.requireUser();
        return passkeys.registrationOptions(access.sessionId().toString(), access.actorId());
    }

    @SystemTransactional
    public Enrolled registerPasskey(String label, JsonNode credential) {
        AccessContext access = CurrentAccess.requireUser();
        passkeys.register(access.sessionId().toString(), access.actorId(), label, credential);
        audit.record(AuditEvent.of(AuditEventType.PASSKEY_REGISTERED)
                .target("USER", access.actorId(), access.actorLabel())
                .with("label", label));
        return completeEnrollment(
                access, AuthMethod.PASSKEY, "The passkey \"" + label + "\" was added to your account.");
    }

    /** Enrolling proves possession of the factor, so the current session rises to level 2 at once. */
    private Enrolled completeEnrollment(AccessContext access, AuthMethod method, String notice) {
        List<String> codes =
                recoveryCodes.remaining(access.actorId()) == 0 ? recoveryCodes.regenerate(access.actorId()) : null;
        refreshFlag(access.actorId());
        sessions.completeAction(access.sessionId(), RequiredAction.ENROLL_MFA);
        IssuedSession session = sessions.elevate(access.sessionId(), Set.of(method));
        notifications.factorChanged(access.actorLabel(), access.displayName(), notice);
        return new Enrolled(session, codes);
    }

    @SystemTransactional
    public void removeTotp() {
        AccessContext access = CurrentAccess.requireUser();
        if (!totp.remove(access.actorId())) {
            throw ApiException.notFound("Authenticator app");
        }
        afterRemoval(access, AuditEventType.MFA_REMOVED, "The authenticator app was removed from your account.");
    }

    @SystemTransactional
    public void removePasskey(UUID id) {
        AccessContext access = CurrentAccess.requireUser();
        String label = passkeyStore.remove(access.actorId(), id);
        if (label == null) {
            throw ApiException.notFound("Passkey");
        }
        afterRemoval(
                access, AuditEventType.PASSKEY_REMOVED, "The passkey \"" + label + "\" was removed from your account.");
    }

    private void afterRemoval(AccessContext access, AuditEventType type, String notice) {
        if (!refreshFlag(access.actorId())) {
            recoveryCodes.remove(access.actorId());
        }
        sessions.revokeUser(access.actorId(), access.sessionId(), RevocationReason.MFA_CHANGED, access.actorId());
        notifications.factorChanged(access.actorLabel(), access.displayName(), notice);
        audit.record(AuditEvent.of(type).target("USER", access.actorId(), access.actorLabel()));
    }

    @SystemTransactional
    public List<String> regenerateRecoveryCodes() {
        AccessContext access = CurrentAccess.requireUser();
        if (available(access.actorId()).isEmpty()) {
            throw ApiException.conflict("Set up an authenticator app or passkey first");
        }
        List<String> codes = recoveryCodes.regenerate(access.actorId());
        audit.record(AuditEvent.of(AuditEventType.RECOVERY_CODES_GENERATED)
                .target("USER", access.actorId(), access.actorLabel()));
        return codes;
    }

    /**
     * Clears a member's factors when they are locked out. Refused if the person also belongs to another organization,
     * because factors are shared and one tenant must not weaken an account another tenant relies on.
     */
    @SystemTransactional
    public void resetByAdministrator(UUID userId) {
        AccessContext access = CurrentAccess.require();
        if (!accounts.belongsOnlyTo(userId, access.organizationId())) {
            throw new ApiException(
                    ErrorCode.POLICY_VIOLATION,
                    "This person also belongs to another organization. They need to use a recovery code instead");
        }
        UserAccount account = accounts.findById(userId).orElseThrow(() -> ApiException.notFound("Member"));
        totp.remove(userId);
        passkeyStore.removeAll(userId);
        recoveryCodes.remove(userId);
        refreshFlag(userId);
        sessions.revokeUser(userId, null, RevocationReason.MFA_CHANGED, access.actorId());
        notifications.factorChanged(
                account.getEmail(),
                account.getDisplayName(),
                "An administrator reset the sign-in methods on your account. You can set them up again after signing in.");
        audit.record(AuditEvent.of(AuditEventType.MFA_RESET_BY_ADMIN).target("USER", userId, account.getEmail()));
    }

    private boolean hasTotp(UUID userId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM mfa_methods WHERE user_id = :userId AND status = 'ACTIVE')")
                .param("userId", userId)
                .query(Boolean.class)
                .single();
    }

    /** @return whether any factor is left */
    private boolean refreshFlag(UUID userId) {
        return jdbc.sql("""
                        UPDATE users SET mfa_enabled =
                            EXISTS (SELECT 1 FROM mfa_methods WHERE user_id = :userId AND status = 'ACTIVE')
                            OR EXISTS (SELECT 1 FROM webauthn_credentials WHERE user_id = :userId)
                        WHERE id = :userId RETURNING mfa_enabled
                        """).param("userId", userId).query(Boolean.class).single();
    }
}
