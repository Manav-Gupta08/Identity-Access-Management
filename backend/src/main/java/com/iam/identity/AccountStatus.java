package com.iam.identity;

public enum AccountStatus {
    /** The address has not been confirmed, or an administrator created the account and it was never activated. */
    PENDING_VERIFICATION,
    ACTIVE,
    DISABLED
}
