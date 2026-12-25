package com.iam.audit;

/** Everything the platform records about administration and security, with its category and default severity. */
public enum AuditEventType {
    ORGANIZATION_CREATED(Category.ORGANIZATION, Severity.INFO),
    ORGANIZATION_UPDATED(Category.ORGANIZATION, Severity.INFO),

    USER_CREATED(Category.IDENTITY, Severity.INFO),
    USER_REGISTERED(Category.IDENTITY, Severity.INFO),
    USER_UPDATED(Category.IDENTITY, Severity.INFO),
    USER_SUSPENDED(Category.IDENTITY, Severity.WARNING),
    USER_DEACTIVATED(Category.IDENTITY, Severity.WARNING),
    USER_REACTIVATED(Category.IDENTITY, Severity.INFO),
    USER_REMOVED(Category.IDENTITY, Severity.WARNING),
    USER_UNLOCKED(Category.IDENTITY, Severity.INFO),
    USER_AUTO_SUSPENDED(Category.IDENTITY, Severity.WARNING),
    INVITATION_SENT(Category.IDENTITY, Severity.INFO),
    INVITATION_REVOKED(Category.IDENTITY, Severity.INFO),
    INVITATION_ACCEPTED(Category.IDENTITY, Severity.INFO),
    EMAIL_VERIFIED(Category.IDENTITY, Severity.INFO),
    EMAIL_CHANGE_REQUESTED(Category.IDENTITY, Severity.INFO),
    EMAIL_CHANGED(Category.IDENTITY, Severity.WARNING),
    PROFILE_UPDATED(Category.IDENTITY, Severity.INFO),

    PASSWORD_CHANGED(Category.CREDENTIAL, Severity.INFO),
    PASSWORD_RESET_REQUESTED(Category.CREDENTIAL, Severity.INFO),
    PASSWORD_RESET_COMPLETED(Category.CREDENTIAL, Severity.WARNING),
    PASSWORD_CHANGE_FORCED(Category.CREDENTIAL, Severity.INFO),
    MFA_ENROLLED(Category.CREDENTIAL, Severity.INFO),
    MFA_REMOVED(Category.CREDENTIAL, Severity.WARNING),
    MFA_RESET_BY_ADMIN(Category.CREDENTIAL, Severity.WARNING),
    RECOVERY_CODES_GENERATED(Category.CREDENTIAL, Severity.INFO),
    PASSKEY_REGISTERED(Category.CREDENTIAL, Severity.INFO),
    PASSKEY_REMOVED(Category.CREDENTIAL, Severity.WARNING),

    SESSION_REVOKED(Category.SESSION, Severity.INFO),
    SESSIONS_REVOKED(Category.SESSION, Severity.INFO),

    ROLE_CREATED(Category.ACCESS, Severity.INFO),
    ROLE_UPDATED(Category.ACCESS, Severity.INFO),
    ROLE_DELETED(Category.ACCESS, Severity.WARNING),
    ROLE_PERMISSIONS_CHANGED(Category.ACCESS, Severity.WARNING),
    USER_ROLES_CHANGED(Category.ACCESS, Severity.WARNING),
    PERMISSION_CREATED(Category.ACCESS, Severity.INFO),
    PERMISSION_DELETED(Category.ACCESS, Severity.INFO),

    APPLICATION_REGISTERED(Category.APPLICATION, Severity.INFO),
    APPLICATION_UPDATED(Category.APPLICATION, Severity.INFO),
    APPLICATION_ENABLED(Category.APPLICATION, Severity.INFO),
    APPLICATION_DISABLED(Category.APPLICATION, Severity.WARNING),
    APPLICATION_DELETED(Category.APPLICATION, Severity.WARNING),
    CLIENT_CREATED(Category.APPLICATION, Severity.INFO),
    CLIENT_UPDATED(Category.APPLICATION, Severity.INFO),
    CLIENT_SECRET_ROTATED(Category.APPLICATION, Severity.WARNING),
    CLIENT_REVOKED(Category.APPLICATION, Severity.WARNING),
    CONSENT_GRANTED(Category.APPLICATION, Severity.INFO),
    CONSENT_REVOKED(Category.APPLICATION, Severity.INFO),

    SECURITY_POLICY_UPDATED(Category.POLICY, Severity.WARNING),
    ACCESS_POLICY_CREATED(Category.POLICY, Severity.INFO),
    ACCESS_POLICY_UPDATED(Category.POLICY, Severity.INFO),
    ACCESS_POLICY_DELETED(Category.POLICY, Severity.WARNING),

    AUDIT_EXPORTED(Category.SECURITY, Severity.INFO),
    ACCESS_DENIED(Category.SECURITY, Severity.WARNING),
    APPLICATION_ACCESS_DENIED(Category.SECURITY, Severity.WARNING),
    ACCOUNT_LOCKED(Category.SECURITY, Severity.WARNING),
    REFRESH_TOKEN_REUSED(Category.SECURITY, Severity.CRITICAL),
    CREDENTIAL_STUFFING_SUSPECTED(Category.SECURITY, Severity.CRITICAL),
    LOGIN_AFTER_FAILURES(Category.SECURITY, Severity.WARNING),
    NEW_SIGN_IN_LOCATION(Category.SECURITY, Severity.INFO),
    RECOVERY_CODE_USED(Category.SECURITY, Severity.WARNING);

    private final Category category;
    private final Severity severity;

    AuditEventType(Category category, Severity severity) {
        this.category = category;
        this.severity = severity;
    }

    public Category category() {
        return category;
    }

    public Severity severity() {
        return severity;
    }

    public enum Category {
        ORGANIZATION,
        IDENTITY,
        CREDENTIAL,
        SESSION,
        ACCESS,
        APPLICATION,
        POLICY,
        SECURITY
    }

    public enum Severity {
        INFO,
        WARNING,
        CRITICAL
    }

    public enum Result {
        SUCCESS,
        FAILURE,
        DENIED
    }
}
