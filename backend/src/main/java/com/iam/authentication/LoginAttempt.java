package com.iam.authentication;

import com.iam.common.security.AuthMethod;
import java.util.Set;
import java.util.UUID;

/** A sign-in whose password was right but whose second factor is still missing. Held in Redis for a few minutes. */
record LoginAttempt(
        UUID userId, UUID organizationId, UUID membershipId, Set<AuthMethod> proven, Set<AuthMethod> options) {}
