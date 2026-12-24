package com.iam.authentication;

import com.iam.audit.AuthenticationEventService;
import com.iam.audit.AuthenticationEventType;
import com.iam.common.error.ApiException;
import com.iam.common.error.ErrorCode;
import com.iam.common.security.AccessContext;
import com.iam.common.security.AuthMethod;
import com.iam.common.security.CurrentAccess;
import com.iam.common.web.RateLimiter;
import com.iam.identity.AccountService;
import com.iam.identity.UserAccount;
import com.iam.mfa.FactorService;
import com.iam.mfa.PasskeyService;
import com.iam.session.IssuedSession;
import com.iam.session.SessionService;
import java.util.EnumSet;
import java.util.Set;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

/**
 * Asks a signed-in person to prove a credential again. Someone with a second factor must use it; accepting their
 * password alone would let a stolen password defeat the factor.
 */
@Service
class StepUpService {

    private static final int ATTEMPTS_PER_MINUTE = 5;
    private static final String PASSKEY_FLOW = "step-up:";

    private final AccountService accounts;
    private final FactorService factors;
    private final PasskeyService passkeys;
    private final SessionService sessions;
    private final AuthenticationEventService events;
    private final RateLimiter rateLimiter;

    StepUpService(
            AccountService accounts,
            FactorService factors,
            PasskeyService passkeys,
            SessionService sessions,
            AuthenticationEventService events,
            RateLimiter rateLimiter) {
        this.accounts = accounts;
        this.factors = factors;
        this.passkeys = passkeys;
        this.sessions = sessions;
        this.events = events;
        this.rateLimiter = rateLimiter;
    }

    Set<AuthMethod> methods() {
        Set<AuthMethod> enrolled = factors.available(CurrentAccess.requireUser().actorId());
        return enrolled.isEmpty() ? EnumSet.of(AuthMethod.PASSWORD) : enrolled;
    }

    IssuedSession confirm(AuthMethod method, String value) {
        AccessContext access = begin();
        boolean valid = methods().contains(method)
                && (method == AuthMethod.PASSWORD
                        ? passwordMatches(access, value)
                        : factors.verifyCode(access.actorId(), method, value));
        return finish(access, method, valid);
    }

    JsonNode passkeyOptions() {
        AccessContext access = CurrentAccess.requireUser();
        return passkeys.assertionOptions(PASSKEY_FLOW + access.sessionId(), access.actorId());
    }

    IssuedSession confirmPasskey(JsonNode credential) {
        AccessContext access = begin();
        boolean valid = passkeys.verify(PASSKEY_FLOW + access.sessionId(), access.actorId(), credential)
                .isPresent();
        return finish(access, AuthMethod.PASSKEY, valid);
    }

    private AccessContext begin() {
        AccessContext access = CurrentAccess.requireUser();
        rateLimiter.check("step-up", access.actorId(), ATTEMPTS_PER_MINUTE);
        return access;
    }

    private boolean passwordMatches(AccessContext access, String password) {
        UserAccount account = accounts.findById(access.actorId()).orElseThrow();
        return accounts.passwordMatches(account, password);
    }

    private IssuedSession finish(AccessContext access, AuthMethod method, boolean valid) {
        if (!valid) {
            events.failed(
                    AuthenticationEventType.STEP_UP,
                    access.organizationId(),
                    access.actorId(),
                    method,
                    "wrong_credential");
            throw method == AuthMethod.PASSWORD
                    ? new ApiException(ErrorCode.INVALID_CREDENTIALS, "The password is incorrect")
                    : new ApiException(ErrorCode.INVALID_CODE);
        }
        events.succeeded(
                AuthenticationEventType.STEP_UP, access.organizationId(), access.actorId(), access.sessionId(), method);
        return sessions.elevate(access.sessionId(), EnumSet.of(method));
    }
}
