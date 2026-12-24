package com.iam.authentication;

import com.iam.audit.AuditEvent;
import com.iam.audit.AuditEventType;
import com.iam.audit.AuditEventType.Result;
import com.iam.audit.AuditService;
import com.iam.audit.AuthenticationEventService;
import com.iam.audit.AuthenticationEventType;
import com.iam.authentication.LoginOutcome.ChallengeRequired;
import com.iam.authentication.LoginOutcome.Completed;
import com.iam.authorization.EffectiveAccessResolver;
import com.iam.common.config.IamProperties;
import com.iam.common.crypto.SecureTokens;
import com.iam.common.error.ApiException;
import com.iam.common.error.ErrorCode;
import com.iam.common.security.AuthMethod;
import com.iam.common.security.RequiredAction;
import com.iam.common.tenancy.TenantScope;
import com.iam.common.web.EphemeralStore;
import com.iam.common.web.RateLimiter;
import com.iam.common.web.RequestMetadata;
import com.iam.identity.AccountService;
import com.iam.identity.AccountStatus;
import com.iam.identity.LoginThrottle;
import com.iam.identity.UserAccount;
import com.iam.membership.Membership;
import com.iam.membership.MembershipService;
import com.iam.membership.MembershipService.Affiliation;
import com.iam.mfa.FactorService;
import com.iam.mfa.PasskeyService;
import com.iam.notification.Notifications;
import com.iam.policy.SecurityPolicy;
import com.iam.policy.SecurityPolicyService;
import com.iam.session.IssuedSession;
import com.iam.session.SessionDraft;
import com.iam.session.SessionService;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

/**
 * The sign-in flow: password or passkey, then a second factor where one is enrolled, then a session bound to one
 * organization. Not transactional as a whole, because password hashing must never hold a database connection; each
 * step commits on its own.
 */
@Service
public class LoginService {

    private static final String ATTEMPT = "login";
    private static final Duration ATTEMPT_LIFETIME = Duration.ofMinutes(5);
    private static final int MAX_CODE_ATTEMPTS = 5;

    private final AccountService accounts;
    private final LoginThrottle throttle;
    private final MembershipService memberships;
    private final SecurityPolicyService policies;
    private final FactorService factors;
    private final PasskeyService passkeys;
    private final SessionService sessions;
    private final EffectiveAccessResolver effectiveAccess;
    private final AuthenticationEventService events;
    private final AuditService audit;
    private final ThreatDetector threats;
    private final Notifications notifications;
    private final EphemeralStore ephemeral;
    private final RateLimiter rateLimiter;
    private final IamProperties.RateLimits limits;
    private final Clock clock;

    LoginService(
            AccountService accounts,
            LoginThrottle throttle,
            MembershipService memberships,
            SecurityPolicyService policies,
            FactorService factors,
            PasskeyService passkeys,
            SessionService sessions,
            EffectiveAccessResolver effectiveAccess,
            AuthenticationEventService events,
            AuditService audit,
            ThreatDetector threats,
            Notifications notifications,
            EphemeralStore ephemeral,
            RateLimiter rateLimiter,
            IamProperties properties,
            Clock clock) {
        this.accounts = accounts;
        this.throttle = throttle;
        this.memberships = memberships;
        this.policies = policies;
        this.factors = factors;
        this.passkeys = passkeys;
        this.sessions = sessions;
        this.effectiveAccess = effectiveAccess;
        this.events = events;
        this.audit = audit;
        this.threats = threats;
        this.notifications = notifications;
        this.ephemeral = ephemeral;
        this.rateLimiter = rateLimiter;
        this.limits = properties.rateLimits();
        this.clock = clock;
    }

    /** @param organizationSlug where to sign in, or null for the most recently used organization */
    public LoginOutcome loginWithPassword(String email, String password, String organizationSlug) {
        String normalized = UserAccount.normalizeEmail(email);
        rateLimiter.check("login-ip", RequestMetadata.current().ipAddress(), limits.loginPerIp());
        rateLimiter.check("login-account", normalized, limits.loginPerAccount());

        UserAccount account = accounts.findByEmail(normalized).orElse(null);
        boolean correct = accounts.passwordMatches(account, password);
        if (account == null) {
            events.failed(AuthenticationEventType.LOGIN, null, null, AuthMethod.PASSWORD, "unknown_account");
            threats.loginFailed(normalized, null);
            throw new ApiException(ErrorCode.INVALID_CREDENTIALS);
        }
        List<Affiliation> affiliations = memberships.affiliations(account.getId());
        UUID reportTo = affiliations.isEmpty() ? null : affiliations.getFirst().organizationId();
        if (account.isLocked(clock.instant())) {
            // Same answer as a wrong password: saying "locked" would confirm that the account exists.
            events.failed(AuthenticationEventType.LOGIN, reportTo, account.getId(), AuthMethod.PASSWORD, "locked");
            throw new ApiException(ErrorCode.INVALID_CREDENTIALS);
        }
        if (!correct || account.getStatus() == AccountStatus.DISABLED) {
            recordFailure(account, reportTo, correct ? "account_disabled" : "wrong_password", AuthMethod.PASSWORD);
            threats.loginFailed(normalized, reportTo);
            throw new ApiException(ErrorCode.INVALID_CREDENTIALS);
        }
        // From here on the password was right, so more specific answers no longer help an attacker.
        if (account.getStatus() == AccountStatus.PENDING_VERIFICATION) {
            events.failed(
                    AuthenticationEventType.LOGIN,
                    reportTo,
                    account.getId(),
                    AuthMethod.PASSWORD,
                    "email_not_verified");
            throw new ApiException(ErrorCode.EMAIL_NOT_VERIFIED);
        }
        accounts.rehashIfNeeded(account.getId(), password);
        Affiliation target = choose(account, affiliations, organizationSlug);
        SecurityPolicy policy = policy(target.organizationId());
        requireMethodAllowed(policy, AuthMethod.PASSWORD, account, target);

        Set<AuthMethod> options = factors.available(account.getId());
        if (options.isEmpty()) {
            return complete(account, target, policy, EnumSet.of(AuthMethod.PASSWORD));
        }
        String token = SecureTokens.token();
        ephemeral.put(
                ATTEMPT,
                token,
                new LoginAttempt(
                        account.getId(),
                        target.organizationId(),
                        target.membershipId(),
                        EnumSet.of(AuthMethod.PASSWORD),
                        options),
                ATTEMPT_LIFETIME);
        return new ChallengeRequired(token, options);
    }

    /** Answers the second-factor challenge with a typed code. */
    public Completed completeWithCode(String attemptToken, AuthMethod method, String code) {
        LoginAttempt attempt = useAttempt(attemptToken);
        if (!attempt.options().contains(method) || !factors.verifyCode(attempt.userId(), method, code)) {
            throw codeRejected(attempt, method);
        }
        return completeAttempt(attemptToken, attempt, method);
    }

    public JsonNode passkeyChallenge(String attemptToken) {
        LoginAttempt attempt = findAttempt(attemptToken);
        return passkeys.assertionOptions(attemptToken, attempt.userId());
    }

    /** Answers the second-factor challenge with a passkey. */
    public Completed completeWithPasskey(String attemptToken, JsonNode credential) {
        LoginAttempt attempt = useAttempt(attemptToken);
        if (passkeys.verify(attemptToken, attempt.userId(), credential).isEmpty()) {
            throw codeRejected(attempt, AuthMethod.PASSKEY);
        }
        return completeAttempt(attemptToken, attempt, AuthMethod.PASSKEY);
    }

    /** Starts a sign-in that needs no email or password. */
    public ChallengeWithOptions beginPasswordless() {
        rateLimiter.check("login-ip", RequestMetadata.current().ipAddress(), limits.loginPerIp());
        String token = SecureTokens.token();
        return new ChallengeWithOptions(token, passkeys.assertionOptions(token, null));
    }

    public record ChallengeWithOptions(String attemptToken, JsonNode options) {}

    public Completed completePasswordless(String attemptToken, JsonNode credential, String organizationSlug) {
        rateLimiter.check("login-ip", RequestMetadata.current().ipAddress(), limits.loginPerIp());
        if (attemptToken == null) {
            throw new ApiException(ErrorCode.LOGIN_EXPIRED);
        }
        UserAccount account = passkeys.verify(attemptToken, null, credential)
                .flatMap(accounts::findById)
                .orElse(null);
        if (account == null || account.getStatus() != AccountStatus.ACTIVE) {
            events.failed(
                    AuthenticationEventType.LOGIN,
                    null,
                    account == null ? null : account.getId(),
                    AuthMethod.PASSKEY,
                    account == null ? "passkey_rejected" : "account_disabled");
            throw new ApiException(ErrorCode.INVALID_CREDENTIALS, "That passkey could not be verified");
        }
        Affiliation target = choose(account, memberships.affiliations(account.getId()), organizationSlug);
        SecurityPolicy policy = policy(target.organizationId());
        requireMethodAllowed(policy, AuthMethod.PASSKEY, account, target);
        return complete(account, target, policy, EnumSet.of(AuthMethod.PASSKEY));
    }

    /**
     * Moves an established identity into another of its organizations, under that organization's rules. A stricter
     * target may therefore ask for enrollment, or refuse the methods used so far.
     */
    public Completed switchOrganization(UUID userId, String organizationSlug, Set<AuthMethod> proven) {
        UserAccount account = accounts.findById(userId).orElseThrow();
        Affiliation target = choose(account, memberships.affiliations(userId), organizationSlug);
        SecurityPolicy policy = policy(target.organizationId());
        AuthMethod primary = proven.contains(AuthMethod.PASSWORD) ? AuthMethod.PASSWORD : AuthMethod.PASSKEY;
        requireMethodAllowed(policy, primary, account, target);
        return complete(account, target, policy, proven);
    }

    private Completed completeAttempt(String attemptToken, LoginAttempt attempt, AuthMethod method) {
        // Whoever removes the attempt owns it; a parallel request with the same token finds nothing.
        if (ephemeral.take(ATTEMPT, attemptToken, LoginAttempt.class).isEmpty()) {
            throw new ApiException(ErrorCode.LOGIN_EXPIRED);
        }
        UserAccount account = accounts.findById(attempt.userId())
                .filter(found -> found.getStatus() == AccountStatus.ACTIVE)
                .orElseThrow(() -> new ApiException(ErrorCode.LOGIN_EXPIRED));
        Affiliation target = memberships.affiliations(attempt.userId()).stream()
                .filter(affiliation -> affiliation.membershipId().equals(attempt.membershipId()))
                .findFirst()
                .orElseThrow(() -> new ApiException(ErrorCode.LOGIN_EXPIRED));
        events.succeeded(
                AuthenticationEventType.MFA_CHALLENGE, attempt.organizationId(), attempt.userId(), null, method);
        if (method == AuthMethod.RECOVERY_CODE) {
            audit.recordIndependently(AuditEvent.of(AuditEventType.RECOVERY_CODE_USED)
                    .organization(attempt.organizationId())
                    .user(account.getId(), account.getEmail())
                    .target("USER", account.getId(), account.getEmail()));
        }
        Set<AuthMethod> proven = EnumSet.copyOf(attempt.proven());
        proven.add(method);
        return complete(account, target, policy(target.organizationId()), proven);
    }

    private Completed complete(UserAccount account, Affiliation target, SecurityPolicy policy, Set<AuthMethod> proven) {
        Instant now = clock.instant();
        IssuedSession session = sessions.create(new SessionDraft(
                account.getId(),
                target.organizationId(),
                target.membershipId(),
                proven,
                requiredActions(account, target, policy, proven, now),
                policy.sessionLifetime(),
                policy.idleTimeout()));
        int precedingFailures = throttle.recordSuccess(account.getId(), target.membershipId(), now);
        events.succeeded(
                AuthenticationEventType.LOGIN,
                target.organizationId(),
                account.getId(),
                session.id(),
                proven.contains(AuthMethod.PASSWORD) ? AuthMethod.PASSWORD : AuthMethod.PASSKEY);
        threats.loginSucceeded(account, target.organizationId(), session.id(), precedingFailures);
        return new Completed(session);
    }

    private Set<RequiredAction> requiredActions(
            UserAccount account, Affiliation target, SecurityPolicy policy, Set<AuthMethod> proven, Instant now) {
        Set<RequiredAction> actions = EnumSet.noneOf(RequiredAction.class);
        if (SessionDraft.assuranceOf(proven) < 2 && !account.isMfaEnabled() && mfaRequired(target, policy)) {
            actions.add(RequiredAction.ENROLL_MFA);
        }
        if (proven.contains(AuthMethod.PASSWORD)) {
            boolean forced = memberships
                    .find(target.organizationId(), account.getId())
                    .map(Membership::isPasswordChangeRequired)
                    .orElse(false);
            Integer maxAge = policy.getPasswordMaxAgeDays();
            boolean expired = maxAge != null
                    && account.getPasswordChangedAt() != null
                    && account.getPasswordChangedAt()
                            .plus(Duration.ofDays(maxAge))
                            .isBefore(now);
            if (forced || expired) {
                actions.add(RequiredAction.CHANGE_PASSWORD);
            }
        }
        return actions;
    }

    private boolean mfaRequired(Affiliation target, SecurityPolicy policy) {
        return switch (policy.getMfaRequirement()) {
            case OPTIONAL -> false;
            case EVERYONE -> true;
            case ADMINISTRATORS ->
                effectiveAccess.load(target.membershipId()).permissions().stream()
                        .anyMatch(permission -> !permission.endsWith(".read"));
        };
    }

    private Affiliation choose(UserAccount account, List<Affiliation> affiliations, String slug) {
        return affiliations.stream()
                .filter(affiliation ->
                        slug == null || slug.isBlank() || affiliation.slug().equals(slug))
                .findFirst()
                .orElseThrow(() -> {
                    events.failed(AuthenticationEventType.LOGIN, null, account.getId(), null, "no_membership");
                    return new ApiException(
                            ErrorCode.ACCESS_DENIED,
                            slug == null || slug.isBlank()
                                    ? "Your account has no active organization"
                                    : "Your account does not have access to this organization");
                });
    }

    private void requireMethodAllowed(
            SecurityPolicy policy, AuthMethod method, UserAccount account, Affiliation target) {
        if (!policy.allowsMethod(method.name())) {
            events.failed(
                    AuthenticationEventType.LOGIN,
                    target.organizationId(),
                    account.getId(),
                    method,
                    "method_not_allowed");
            throw new ApiException(
                    ErrorCode.POLICY_VIOLATION,
                    method == AuthMethod.PASSWORD
                            ? target.name() + " requires signing in with a passkey"
                            : target.name() + " does not allow signing in with a passkey");
        }
    }

    private LoginAttempt findAttempt(String token) {
        if (token == null) {
            throw new ApiException(ErrorCode.LOGIN_EXPIRED);
        }
        return ephemeral
                .get(ATTEMPT, token, LoginAttempt.class)
                .orElseThrow(() -> new ApiException(ErrorCode.LOGIN_EXPIRED));
    }

    /** Spends one of the few answers each attempt allows. */
    private LoginAttempt useAttempt(String token) {
        LoginAttempt attempt = findAttempt(token);
        if (ephemeral.increment(ATTEMPT, token, ATTEMPT_LIFETIME) > MAX_CODE_ATTEMPTS) {
            ephemeral.remove(ATTEMPT, token);
            throw new ApiException(ErrorCode.LOGIN_EXPIRED);
        }
        return attempt;
    }

    /** Wrong codes count towards account lockout too; otherwise retrying logins would allow unlimited guesses. */
    private ApiException codeRejected(LoginAttempt attempt, AuthMethod method) {
        UserAccount account = accounts.findById(attempt.userId()).orElseThrow();
        events.failed(
                AuthenticationEventType.MFA_CHALLENGE,
                attempt.organizationId(),
                attempt.userId(),
                method,
                "wrong_code");
        countFailure(account, attempt.organizationId());
        return new ApiException(ErrorCode.INVALID_CODE);
    }

    private void recordFailure(UserAccount account, UUID organizationId, String reason, AuthMethod method) {
        events.failed(AuthenticationEventType.LOGIN, organizationId, account.getId(), method, reason);
        countFailure(account, organizationId);
    }

    private void countFailure(UserAccount account, UUID organizationId) {
        LoginThrottle.Failure failure = throttle.recordFailure(account.getId());
        if (failure.justLocked()) {
            audit.recordIndependently(AuditEvent.of(AuditEventType.ACCOUNT_LOCKED)
                    .organization(organizationId)
                    .user(account.getId(), account.getEmail())
                    .target("USER", account.getId(), account.getEmail())
                    .result(Result.FAILURE)
                    .with("failures", failure.count())
                    .with("minutes", failure.lockoutMinutes()));
            notifications.accountLocked(account.getEmail(), account.getDisplayName(), failure.lockoutMinutes());
        }
    }

    private SecurityPolicy policy(UUID organizationId) {
        return TenantScope.callAs(organizationId, null, () -> policies.get(organizationId));
    }
}
