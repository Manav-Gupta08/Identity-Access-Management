package com.iam.policy;

/** Who must use a second factor. Administrators are members holding any permission beyond read access. */
public enum MfaRequirement {
    OPTIONAL,
    ADMINISTRATORS,
    EVERYONE
}
