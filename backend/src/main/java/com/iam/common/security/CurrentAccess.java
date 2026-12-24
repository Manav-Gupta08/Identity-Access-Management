package com.iam.common.security;

import com.iam.common.error.ApiException;
import com.iam.common.error.ErrorCode;
import java.util.Optional;
import org.springframework.security.core.context.SecurityContextHolder;

/** Reads the caller of the current request. */
public final class CurrentAccess {

    private CurrentAccess() {}

    public static Optional<AccessContext> find() {
        return SecurityContextHolder.getContext().getAuthentication() instanceof AccessAuthentication authentication
                ? Optional.of(authentication.getPrincipal())
                : Optional.empty();
    }

    public static AccessContext require() {
        return find().orElseThrow(() -> new ApiException(ErrorCode.UNAUTHENTICATED));
    }

    /** The calling user; machine clients have no personal account and are turned away. */
    public static AccessContext requireUser() {
        AccessContext context = require();
        if (!context.isUser()) {
            throw new ApiException(ErrorCode.ACCESS_DENIED, "This operation is only available to signed-in users");
        }
        return context;
    }
}
