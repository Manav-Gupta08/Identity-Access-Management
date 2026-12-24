package com.iam.common.security;

/** How a user proved their identity, with the matching {@code amr} value from RFC 8176. */
public enum AuthMethod {
    PASSWORD("pwd"),
    TOTP("otp"),
    RECOVERY_CODE("otp"),
    PASSKEY("hwk");

    private final String reference;

    AuthMethod(String reference) {
        this.reference = reference;
    }

    public String reference() {
        return reference;
    }
}
