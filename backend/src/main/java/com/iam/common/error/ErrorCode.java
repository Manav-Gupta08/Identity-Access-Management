package com.iam.common.error;

import org.springframework.http.HttpStatus;

/** Stable, machine-readable error codes returned in the {@code code} member of every problem response. */
public enum ErrorCode {
    VALIDATION_FAILED(HttpStatus.BAD_REQUEST, "The request is not valid"),
    INVALID_TOKEN(HttpStatus.BAD_REQUEST, "This link is invalid or has expired"),
    INVALID_CREDENTIALS(HttpStatus.UNAUTHORIZED, "The email or password is incorrect"),
    INVALID_CODE(HttpStatus.UNAUTHORIZED, "The code is incorrect or has expired"),
    UNAUTHENTICATED(HttpStatus.UNAUTHORIZED, "Sign in to continue"),
    EMAIL_NOT_VERIFIED(HttpStatus.FORBIDDEN, "Verify your email address before signing in"),
    LOGIN_EXPIRED(HttpStatus.UNAUTHORIZED, "This sign-in attempt has expired. Start again"),
    ACCESS_DENIED(HttpStatus.FORBIDDEN, "You do not have permission to do this"),
    STEP_UP_REQUIRED(HttpStatus.FORBIDDEN, "Confirm your identity to continue"),
    ACTION_REQUIRED(HttpStatus.FORBIDDEN, "Finish setting up your account to continue"),
    CSRF_REJECTED(HttpStatus.FORBIDDEN, "The request could not be verified. Reload the page and try again"),
    NOT_FOUND(HttpStatus.NOT_FOUND, "The requested resource does not exist"),
    METHOD_NOT_ALLOWED(HttpStatus.METHOD_NOT_ALLOWED, "This method is not supported here"),
    CONFLICT(HttpStatus.CONFLICT, "The request conflicts with the current state"),
    STALE_VERSION(HttpStatus.CONFLICT, "Someone else changed this in the meantime. Reload and try again"),
    PASSWORD_REJECTED(HttpStatus.UNPROCESSABLE_CONTENT, "The password does not meet the policy"),
    POLICY_VIOLATION(HttpStatus.UNPROCESSABLE_CONTENT, "Organization policy does not allow this"),
    RATE_LIMITED(HttpStatus.TOO_MANY_REQUESTS, "Too many attempts. Wait a moment and try again"),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "Something went wrong on our side");

    private final HttpStatus status;
    private final String defaultDetail;

    ErrorCode(HttpStatus status, String defaultDetail) {
        this.status = status;
        this.defaultDetail = defaultDetail;
    }

    public HttpStatus status() {
        return status;
    }

    public String defaultDetail() {
        return defaultDetail;
    }
}
