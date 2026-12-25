package com.iam.oauth;

import com.iam.common.security.AccessContext;
import com.iam.common.security.AuthMethod;
import java.io.Serial;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.Authentication;

/**
 * The person behind a grant, reduced to what tokens need. Stored in plain columns and rebuilt from them, so no Java
 * types are ever deserialised from the database.
 */
final class GrantPrincipal extends AbstractAuthenticationToken {

    @Serial
    private static final long serialVersionUID = 1L;

    private final UUID userId;
    private final UUID sessionId;
    private final int assuranceLevel;
    private final Set<AuthMethod> authMethods;
    private final Instant authenticatedAt;

    GrantPrincipal(
            UUID userId, UUID sessionId, int assuranceLevel, Set<AuthMethod> authMethods, Instant authenticatedAt) {
        super(List.of());
        this.userId = userId;
        this.sessionId = sessionId;
        this.assuranceLevel = assuranceLevel;
        this.authMethods = authMethods;
        this.authenticatedAt = authenticatedAt;
        setAuthenticated(true);
    }

    /** @return null for grants without a user, such as client credentials */
    static GrantPrincipal from(Authentication authentication) {
        if (authentication instanceof GrantPrincipal principal) {
            return principal;
        }
        if (authentication != null && authentication.getPrincipal() instanceof AccessContext access) {
            return new GrantPrincipal(
                    access.actorId(),
                    access.sessionId(),
                    access.assuranceLevel(),
                    access.authMethods(),
                    access.reauthenticatedAt());
        }
        return null;
    }

    UUID userId() {
        return userId;
    }

    UUID sessionId() {
        return sessionId;
    }

    int assuranceLevel() {
        return assuranceLevel;
    }

    Set<AuthMethod> authMethods() {
        return authMethods;
    }

    Instant authenticatedAt() {
        return authenticatedAt;
    }

    @Override
    public Object getCredentials() {
        return null;
    }

    @Override
    public Object getPrincipal() {
        return userId;
    }

    @Override
    public String getName() {
        return userId.toString();
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof GrantPrincipal that
                && userId.equals(that.userId)
                && Objects.equals(sessionId, that.sessionId);
    }

    @Override
    public int hashCode() {
        return userId.hashCode();
    }
}
