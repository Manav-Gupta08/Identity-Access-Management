package com.iam.session;

import com.iam.common.security.AuthMethod;
import com.iam.common.security.RequiredAction;
import java.time.Duration;
import java.util.Set;
import java.util.UUID;

/** What a completed sign-in establishes. */
public record SessionDraft(
        UUID userId,
        UUID organizationId,
        UUID membershipId,
        Set<AuthMethod> authMethods,
        Set<RequiredAction> requiredActions,
        Duration lifetime,
        Duration idleTimeout) {

    /** A second factor, or a passkey that verified the user, reaches level 2. */
    public static int assuranceOf(Set<AuthMethod> methods) {
        boolean strong = methods.contains(AuthMethod.PASSKEY)
                || methods.contains(AuthMethod.TOTP)
                || methods.contains(AuthMethod.RECOVERY_CODE);
        return strong ? 2 : 1;
    }

    int assuranceLevel() {
        return assuranceOf(authMethods);
    }
}
