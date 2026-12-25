package com.iam.membership;

import com.iam.audit.AuditEvent;
import com.iam.audit.AuditEventType;
import com.iam.audit.AuditService;
import com.iam.authorization.AuthorizationService;
import com.iam.authorization.AuthorizationVersion;
import com.iam.authorization.Permissions;
import com.iam.authorization.role.RoleAssignments;
import com.iam.common.error.ApiException;
import com.iam.common.security.AccessContext;
import com.iam.common.security.CurrentAccess;
import com.iam.common.tenancy.SystemTransactional;
import com.iam.identity.AccountService;
import com.iam.identity.LoginThrottle;
import com.iam.identity.UserAccount;
import com.iam.membership.Membership.Status;
import com.iam.organization.OrganizationService;
import com.iam.session.RevocationReason;
import com.iam.session.SessionService;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * What administrators can do to members. Everything here is limited to the caller's organization: global account data
 * such as the password stays with its owner, who may belong to other organizations too.
 */
@Service
public class MemberService {

    private static final String TARGET = "USER";

    private final MembershipRepository memberships;
    private final MembershipService membershipService;
    private final MemberDirectory directory;
    private final RoleAssignments assignments;
    private final AccountService accounts;
    private final LoginThrottle throttle;
    private final OrganizationService organizations;
    private final SessionService sessions;
    private final AuthorizationService authorization;
    private final AuthorizationVersion version;
    private final AuditService audit;

    public MemberService(
            MembershipRepository memberships,
            MembershipService membershipService,
            MemberDirectory directory,
            RoleAssignments assignments,
            AccountService accounts,
            LoginThrottle throttle,
            OrganizationService organizations,
            SessionService sessions,
            AuthorizationService authorization,
            AuthorizationVersion version,
            AuditService audit) {
        this.memberships = memberships;
        this.membershipService = membershipService;
        this.directory = directory;
        this.assignments = assignments;
        this.accounts = accounts;
        this.throttle = throttle;
        this.organizations = organizations;
        this.sessions = sessions;
        this.authorization = authorization;
        this.version = version;
        this.audit = audit;
    }

    public record Description(String jobTitle, String department, Map<String, String> attributes) {}

    /**
     * Creates an account and emails its owner an activation link. The administrator never sees a password. Accounts are
     * global, so this needs system scope; every tenant-specific step below names the organization explicitly.
     */
    @SystemTransactional
    public UUID create(String email, String displayName, Description description, Set<UUID> roleIds) {
        AccessContext access = CurrentAccess.require();
        assignments.requireAssignable(roleIds, access.organizationId());
        if (accounts.findByEmail(email).isPresent()) {
            throw ApiException.conflict("This address already has an account. Send an invitation instead");
        }
        UserAccount account = accounts.createForActivation(email, displayName);
        Membership membership =
                membershipService.add(access.organizationId(), account.getId(), roleIds, access.actorId());
        membership.describe(description.jobTitle(), description.department(), description.attributes());
        accounts.sendActivation(account, organizationName(access));
        audit.record(AuditEvent.of(AuditEventType.USER_CREATED).target(TARGET, account.getId(), account.getEmail()));
        return account.getId();
    }

    @Transactional
    public MemberView update(UUID userId, Description description) {
        Target target = manageable(userId);
        target.membership().describe(description.jobTitle(), description.department(), description.attributes());
        memberships.saveAndFlush(target.membership());
        audit.record(AuditEvent.of(AuditEventType.USER_UPDATED).target(TARGET, userId, target.email()));
        return directory.get(userId);
    }

    @Transactional
    public MemberView changeStatus(UUID userId, Status status) {
        Target target = manageable(userId);
        Membership membership = target.membership();
        if (membership.getStatus() == status) {
            return directory.get(userId);
        }
        version.bump(membership.getOrganizationId());
        if (status != Status.ACTIVE) {
            assignments.requireNotLastOwner(membership.getOrganizationId(), membership.getId());
        }
        membership.changeStatus(status);
        memberships.saveAndFlush(membership);
        if (status != Status.ACTIVE) {
            endSessions(membership);
        }
        AuditEventType type = switch (status) {
            case ACTIVE -> AuditEventType.USER_REACTIVATED;
            case SUSPENDED -> AuditEventType.USER_SUSPENDED;
            case DEACTIVATED -> AuditEventType.USER_DEACTIVATED;
        };
        audit.record(AuditEvent.of(type).target(TARGET, userId, target.email()));
        return directory.get(userId);
    }

    /** Removes the membership with its roles and sessions. The person's global account remains theirs. */
    @Transactional
    public void remove(UUID userId) {
        Target target = manageable(userId);
        Membership membership = target.membership();
        version.bump(membership.getOrganizationId());
        assignments.requireNotLastOwner(membership.getOrganizationId(), membership.getId());
        endSessions(membership);
        memberships.delete(membership);
        memberships.flush();
        audit.record(AuditEvent.of(AuditEventType.USER_REMOVED).target(TARGET, userId, target.email()));
    }

    @Transactional
    public MemberView replaceRoles(UUID userId, Set<UUID> roleIds) {
        Membership membership = require(userId);
        assignments.replace(
                new RoleAssignments.Subject(
                        membership.getId(), userId, directory.get(userId).email()),
                roleIds);
        return directory.get(userId);
    }

    /**
     * Emails the member a reset link, or a fresh activation link if they never activated. Deliberately not one
     * transaction: the check runs in tenant scope, and only the credential token is issued in system scope.
     */
    public void sendPasswordReset(UUID userId) {
        Target target = manageable(userId);
        if ("PENDING".equals(target.view().status())) {
            accounts.resendActivation(userId, organizationName(CurrentAccess.require()));
        } else {
            accounts.sendPasswordReset(userId);
        }
    }

    /** Makes the member choose a new password the next time they sign in to this organization. */
    @Transactional
    public void requirePasswordChange(UUID userId) {
        Target target = manageable(userId);
        target.membership().requirePasswordChange();
        audit.record(AuditEvent.of(AuditEventType.PASSWORD_CHANGE_FORCED).target(TARGET, userId, target.email()));
    }

    @Transactional
    public MemberView unlock(UUID userId) {
        Target target = manageable(userId);
        throttle.unlock(userId);
        audit.record(AuditEvent.of(AuditEventType.USER_UNLOCKED).target(TARGET, userId, target.email()));
        return directory.get(userId);
    }

    /** Looks up a member the caller may act on: in the same organization, not themselves, and not above them. */
    public Target manageable(UUID userId) {
        AccessContext access = CurrentAccess.require();
        Membership membership = require(userId);
        if (userId.equals(access.actorId())) {
            throw authorization.denied(access, Permissions.USERS_UPDATE, userId.toString(), "self_administration");
        }
        assignments.requireAuthorityOver(membership.getId());
        return new Target(membership, directory.get(userId));
    }

    public record Target(Membership membership, MemberView view) {
        public String email() {
            return view.email();
        }
    }

    private Membership require(UUID userId) {
        return memberships
                .findByOrganizationIdAndUserId(CurrentAccess.require().organizationId(), userId)
                .orElseThrow(() -> ApiException.notFound("Member"));
    }

    private void endSessions(Membership membership) {
        sessions.revokeMember(
                membership.getOrganizationId(),
                membership.getUserId(),
                RevocationReason.ACCOUNT_DISABLED,
                CurrentAccess.require().actorId());
    }

    private String organizationName(AccessContext access) {
        return organizations.findById(access.organizationId()).orElseThrow().getName();
    }
}
