package com.iam.authorization;

import com.iam.audit.AuditEvent;
import com.iam.common.error.ApiException;
import com.iam.common.error.ErrorCode;
import java.io.Serial;

/** A refusal that belongs in the audit log. {@link DenialHandler} records it once the refused work is rolled back. */
class AuthorizationDenied extends ApiException {

    @Serial
    private static final long serialVersionUID = 1L;

    private final transient AuditEvent event;

    AuthorizationDenied(AuditEvent event) {
        super(ErrorCode.ACCESS_DENIED);
        this.event = event;
    }

    AuditEvent event() {
        return event;
    }
}
