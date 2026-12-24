package com.iam.authorization;

import com.iam.audit.AuditEvent;
import com.iam.audit.AuditEventType;
import com.iam.audit.AuditEventType.Result;
import com.iam.audit.AuditService;
import com.iam.authorization.engine.AttributeSource;
import com.iam.authorization.engine.PolicyEngine;
import com.iam.authorization.engine.PolicyEngine.Outcome;
import com.iam.authorization.engine.PolicyRepository;
import com.iam.common.error.ApiException;
import com.iam.common.error.ErrorCode;
import com.iam.common.security.AccessContext;
import com.iam.common.security.CurrentAccess;
import com.iam.common.web.RequestMetadata;
import java.time.Clock;
import java.util.Collection;
import java.util.TreeSet;
import org.springframework.stereotype.Service;

/** The single place that decides whether the caller may perform a management operation. Denies by default. */
@Service
public class AuthorizationService {

    private final PolicyRepository policies;
    private final AuditService audit;
    private final Clock clock;

    public AuthorizationService(PolicyRepository policies, AuditService audit, Clock clock) {
        this.policies = policies;
        this.audit = audit;
        this.clock = clock;
    }

    /**
     * Checks a permission, then any access policy that denies it.
     *
     * @param resourceId the object being acted on, or null for collection-level operations
     */
    public AccessContext require(String permission, String resourceId) {
        AccessContext access = CurrentAccess.require();
        if (!access.has(permission)) {
            throw deny(access, permission, resourceId, "missing_permission");
        }
        AttributeSource attributes = AttributeSource.forManagement(
                access, permission, resourceId, RequestMetadata.current().ipAddress(), clock.instant());
        Outcome outcome = PolicyEngine.evaluateDenials(
                policies.enabledPolicies(access.organizationId(), access.authzVersion()), attributes);
        if (!outcome.allowed()) {
            throw deny(access, permission, resourceId, "policy:" + outcome.decidingPolicy());
        }
        return access;
    }

    /** Requires a recently proved credential. Machine clients cannot satisfy this, which is intentional. */
    public void requireRecentAuthentication() {
        AccessContext access = CurrentAccess.requireUser();
        if (!access.isRecentlyAuthenticated(clock.instant())) {
            throw new ApiException(ErrorCode.STEP_UP_REQUIRED);
        }
    }

    /**
     * Stops privilege escalation: nobody can hand out, or place in a role, a permission they do not hold themselves.
     */
    public void requireGrantable(Collection<String> permissions) {
        AccessContext access = CurrentAccess.require();
        TreeSet<String> beyond = new TreeSet<>(permissions);
        beyond.removeAll(access.permissions());
        if (!beyond.isEmpty()) {
            throw deny(access, Permissions.ROLES_ASSIGN, null, "escalation:" + String.join(",", beyond));
        }
    }

    /** Ownership moves only between owners, whatever permissions someone else has collected. */
    public void requireOwner() {
        AccessContext access = CurrentAccess.require();
        if (!access.isOwner()) {
            throw deny(access, Permissions.ROLES_ASSIGN, null, "owner_only");
        }
    }

    /** Records the refusal and returns the exception to throw. */
    public ApiException deny(AccessContext access, String permission, String resourceId, String reason) {
        audit.recordIndependently(AuditEvent.of(AuditEventType.ACCESS_DENIED)
                .organization(access.organizationId())
                .target("PERMISSION", resourceId, permission)
                .result(Result.DENIED)
                .with("reason", reason));
        return new ApiException(ErrorCode.ACCESS_DENIED);
    }
}
