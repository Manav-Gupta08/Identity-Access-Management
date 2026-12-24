package com.iam.authorization.engine;

import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Everything needed to decide whether a person may use an application, gathered fresh for each decision. */
public record ApplicationAccessRequest(
        UUID organizationId,
        String organizationSlug,
        boolean organizationActive,
        UUID userId,
        String email,
        boolean accountActive,
        boolean membershipActive,
        String jobTitle,
        String department,
        Map<String, Object> attributes,
        Set<String> organizationRoles,
        UUID applicationId,
        String applicationName,
        String applicationType,
        boolean applicationEnabled,
        boolean assignmentRequired,
        Set<String> applicationRoles,
        int requiredAssuranceLevel,
        Set<String> allowedAuthMethods,
        int assuranceLevel,
        Set<String> authMethods,
        String ipAddress,
        Instant at) {}
