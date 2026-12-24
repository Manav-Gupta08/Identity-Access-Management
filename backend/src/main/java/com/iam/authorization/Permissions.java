package com.iam.authorization;

/** Keys of the built-in permission catalogue. */
public final class Permissions {

    public static final String ORGANIZATION_READ = "organization.read";
    public static final String ORGANIZATION_UPDATE = "organization.update";
    public static final String USERS_READ = "users.read";
    public static final String USERS_CREATE = "users.create";
    public static final String USERS_INVITE = "users.invite";
    public static final String USERS_UPDATE = "users.update";
    public static final String USERS_DISABLE = "users.disable";
    public static final String ROLES_READ = "roles.read";
    public static final String ROLES_MANAGE = "roles.manage";
    public static final String ROLES_ASSIGN = "roles.assign";
    public static final String APPLICATIONS_READ = "applications.read";
    public static final String APPLICATIONS_CREATE = "applications.create";
    public static final String APPLICATIONS_MANAGE = "applications.manage";
    public static final String SESSIONS_READ = "sessions.read";
    public static final String SESSIONS_REVOKE = "sessions.revoke";
    public static final String AUDIT_READ = "audit.read";
    public static final String AUDIT_EXPORT = "audit.export";
    public static final String POLICIES_READ = "policies.read";
    public static final String POLICIES_MANAGE = "policies.manage";

    private Permissions() {}
}
