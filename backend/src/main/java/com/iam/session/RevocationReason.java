package com.iam.session;

public enum RevocationReason {
    LOGOUT,
    REVOKED_BY_USER,
    REVOKED_BY_ADMIN,
    PASSWORD_CHANGED,
    MFA_CHANGED,
    ACCOUNT_DISABLED,
    ROTATED,
    ORGANIZATION_SWITCHED
}
