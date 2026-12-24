package com.iam.common.security;

/** Something a signed-in user must do before the session can be used for anything else. */
public enum RequiredAction {
    CHANGE_PASSWORD,
    ENROLL_MFA
}
