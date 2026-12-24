package com.iam.authentication;

import com.iam.audit.AuditEvent;
import com.iam.audit.AuditEventType;
import com.iam.audit.AuditService;
import com.iam.common.config.IamProperties;
import com.iam.common.error.ApiException;
import com.iam.common.error.ErrorCode;
import com.iam.common.security.AccessContext;
import com.iam.common.tenancy.TenantScope;
import com.iam.identity.AccountService;
import com.iam.identity.UserAccount;
import com.iam.membership.InvitationService;
import com.iam.membership.InvitationService.Pending;
import com.iam.membership.MembershipService;
import com.iam.notification.Notifications;
import com.iam.organization.Organization;
import com.iam.organization.OrganizationService;
import com.iam.policy.SecurityPolicy;
import com.iam.policy.SecurityPolicyService;
import java.util.Optional;
import org.springframework.stereotype.Service;

/**
 * Creates accounts for people who are not signed in. The answer never depends on whether an address is already
 * registered; its owner learns that by email instead.
 */
@Service
class RegistrationService {

    private static final String MEMBER_ROLE = "MEMBER";

    private final AccountService accounts;
    private final OrganizationService organizations;
    private final MembershipService memberships;
    private final InvitationService invitations;
    private final SecurityPolicyService policies;
    private final Notifications notifications;
    private final AuditService audit;
    private final SystemUnitOfWork system;
    private final boolean organizationsEnabled;

    RegistrationService(
            AccountService accounts,
            OrganizationService organizations,
            MembershipService memberships,
            InvitationService invitations,
            SecurityPolicyService policies,
            Notifications notifications,
            AuditService audit,
            SystemUnitOfWork system,
            IamProperties properties) {
        this.accounts = accounts;
        this.organizations = organizations;
        this.memberships = memberships;
        this.invitations = invitations;
        this.policies = policies;
        this.notifications = notifications;
        this.audit = audit;
        this.system = system;
        this.organizationsEnabled = properties.registration().organizationsEnabled();
    }

    record Applicant(String email, String displayName, String password) {}

    /** Public facts about an organization, used to tailor its sign-in page. */
    record LoginInfo(
            String name, String slug, boolean selfRegistration, boolean passwordAllowed, boolean passkeyAllowed) {}

    record InvitationPreview(String organizationName, String organizationSlug, String email, boolean accountExists) {}

    boolean organizationsEnabled() {
        return organizationsEnabled;
    }

    LoginInfo loginInfo(String slug) {
        Organization organization = organizations
                .findBySlug(slug)
                .filter(Organization::isActive)
                .orElseThrow(() -> ApiException.notFound("Organization"));
        SecurityPolicy policy = policyOf(organization);
        return new LoginInfo(
                organization.getName(),
                organization.getSlug(),
                policy.isSelfRegistrationEnabled(),
                policy.allowsMethod("PASSWORD"),
                policy.allowsMethod("PASSKEY"));
    }

    /** Registers a person together with a new organization they own. */
    void registerOrganization(Applicant applicant, String organizationName, String slug) {
        if (!organizationsEnabled) {
            throw new ApiException(ErrorCode.POLICY_VIOLATION, "Creating organizations is turned off");
        }
        accounts.checkNewPassword(applicant.password(), applicant.email(), applicant.displayName());
        String hash = accounts.hash(applicant.password());
        if (notifyIfRegistered(applicant.email())) {
            return;
        }
        system.run(() -> {
            UserAccount account = accounts.register(applicant.email(), applicant.displayName(), hash);
            provision(organizationName, slug, account);
        });
    }

    /** Lets a signed-in person start another organization. */
    void createOrganization(AccessContext owner, String name, String slug) {
        if (!organizationsEnabled) {
            throw new ApiException(ErrorCode.POLICY_VIOLATION, "Creating organizations is turned off");
        }
        UserAccount account = accounts.findById(owner.actorId()).orElseThrow();
        system.run(() -> provision(name, slug, account));
    }

    /** Creates the first organization of an installation. Its owner activates the account by email. */
    void bootstrap(String email, String displayName, String organizationName, String slug) {
        system.run(() -> {
            UserAccount owner = accounts.createForActivation(email, displayName);
            provision(organizationName, slug, owner);
            accounts.sendActivation(owner, organizationName);
        });
    }

    private void provision(String name, String slug, UserAccount owner) {
        Organization organization = organizations.create(name, slug);
        memberships.addWithBuiltInRole(organization.getId(), owner.getId(), AccessContext.OWNER_ROLE);
        audit.record(AuditEvent.of(AuditEventType.ORGANIZATION_CREATED)
                .organization(organization.getId())
                .user(owner.getId(), owner.getEmail())
                .target("ORGANIZATION", organization.getId(), organization.getName()));
    }

    /** Registers a person into an existing organization whose policy allows it. */
    void registerMember(Applicant applicant, String slug) {
        Organization organization = organizations
                .findBySlug(slug)
                .filter(Organization::isActive)
                .orElseThrow(() -> ApiException.notFound("Organization"));
        SecurityPolicy policy = policyOf(organization);
        if (!policy.isSelfRegistrationEnabled()
                || !policy.acceptsEmail(UserAccount.normalizeEmail(applicant.email()))) {
            throw new ApiException(
                    ErrorCode.POLICY_VIOLATION, "This organization does not accept registrations from this address");
        }
        accounts.checkNewPassword(applicant.password(), applicant.email(), applicant.displayName());
        String hash = accounts.hash(applicant.password());
        if (notifyIfRegistered(applicant.email())) {
            return;
        }
        system.run(() -> {
            UserAccount account = accounts.register(applicant.email(), applicant.displayName(), hash);
            memberships.addWithBuiltInRole(organization.getId(), account.getId(), MEMBER_ROLE);
            audit.record(AuditEvent.of(AuditEventType.USER_REGISTERED)
                    .organization(organization.getId())
                    .user(account.getId(), account.getEmail())
                    .target("USER", account.getId(), account.getEmail()));
        });
    }

    InvitationPreview previewInvitation(String token) {
        Pending invitation = invitations.findPending(token);
        return new InvitationPreview(
                invitation.organizationName(),
                invitation.organizationSlug(),
                invitation.email(),
                accounts.findByEmail(invitation.email())
                        .map(account -> account.getPasswordHash() != null)
                        .orElse(false));
    }

    /**
     * Accepts an invitation. An existing account must confirm its password, so a forwarded invitation cannot attach
     * someone else's account to an organization.
     */
    void acceptInvitation(String token, String displayName, String password) {
        Pending invitation = invitations.findPending(token);
        Optional<UserAccount> existing = accounts.findByEmail(invitation.email());
        if (existing.isPresent()) {
            if (!accounts.passwordMatches(existing.get(), password)) {
                throw new ApiException(ErrorCode.INVALID_CREDENTIALS, "The password is incorrect");
            }
            invitations.accept(invitation, existing.get());
            return;
        }
        if (displayName == null || displayName.isBlank()) {
            throw ApiException.invalid("displayName", "must not be blank");
        }
        accounts.checkNewPassword(password, invitation.email(), displayName);
        String hash = accounts.hash(password);
        system.run(
                () -> invitations.accept(invitation, accounts.registerVerified(invitation.email(), displayName, hash)));
    }

    private boolean notifyIfRegistered(String email) {
        Optional<UserAccount> existing = accounts.findByEmail(email);
        existing.ifPresent(account -> notifications.accountExists(account.getEmail(), account.getDisplayName()));
        return existing.isPresent();
    }

    private SecurityPolicy policyOf(Organization organization) {
        return TenantScope.callAs(organization.getId(), null, () -> policies.get(organization.getId()));
    }
}
