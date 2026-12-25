package com.iam.common.security;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Who is making the current request, for which organization, and what they may do. Built from the database on every
 * request and never from anything the client asserts.
 *
 * @param actorId the user, or the OAuth client for machine access
 * @param membershipId null for machine access
 * @param sessionId null for machine access
 * @param authzVersion the organization's authorization version when this was built; keys cached policy data
 */
public record AccessContext(
        ActorType actorType,
        UUID actorId,
        String actorLabel,
        String displayName,
        UUID organizationId,
        String organizationSlug,
        long authzVersion,
        UUID membershipId,
        UUID sessionId,
        Set<String> roles,
        Set<String> permissions,
        int assuranceLevel,
        Set<AuthMethod> authMethods,
        Set<RequiredAction> requiredActions,
        Instant authenticatedAt,
        Instant reauthenticatedAt,
        Duration stepUpWindow,
        String jobTitle,
        String department,
        Map<String, Object> attributes) {

    public static final String OWNER_ROLE = "OWNER";

    /** The same person or client, holding these roles and permissions. */
    public AccessContext granting(Set<String> grantedRoles, Set<String> grantedPermissions) {
        return new AccessContext(
                actorType,
                actorId,
                actorLabel,
                displayName,
                organizationId,
                organizationSlug,
                authzVersion,
                membershipId,
                sessionId,
                grantedRoles,
                grantedPermissions,
                assuranceLevel,
                authMethods,
                requiredActions,
                authenticatedAt,
                reauthenticatedAt,
                stepUpWindow,
                jobTitle,
                department,
                attributes);
    }

    public boolean has(String permission) {
        return permissions.contains(permission);
    }

    public boolean isOwner() {
        return roles.contains(OWNER_ROLE);
    }

    public boolean isUser() {
        return actorType == ActorType.USER;
    }

    /** Whether the user proved a credential recently enough for a sensitive operation. */
    public boolean isRecentlyAuthenticated(Instant now) {
        return reauthenticatedAt != null && now.isBefore(reauthenticatedAt.plus(stepUpWindow));
    }
}
