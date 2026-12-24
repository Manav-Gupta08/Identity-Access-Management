package com.iam.session;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** A session as shown to its owner or an administrator. */
public record SessionView(
        UUID id,
        UUID userId,
        String userEmail,
        String userDisplayName,
        UUID organizationId,
        String organizationName,
        boolean current,
        int assuranceLevel,
        List<String> authMethods,
        String ipAddress,
        String browser,
        String operatingSystem,
        String userAgent,
        Instant createdAt,
        Instant lastActiveAt,
        Instant expiresAt) {}
