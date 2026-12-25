package com.iam.authorization;

import com.iam.audit.AuditService;
import com.iam.common.error.ProblemWriter;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Records refusals after the transaction they ended. Recording them inside it would need a second database connection
 * while the first is still held, and enough refusals at once would leave none for anybody.
 */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
class DenialHandler {

    private final AuditService audit;

    DenialHandler(AuditService audit) {
        this.audit = audit;
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> handle(AuthorizationDenied denied) {
        audit.recordIndependently(denied.event());
        return ResponseEntity.status(denied.code().status())
                .body(ProblemWriter.problem(denied.code(), denied.getMessage(), denied.properties()));
    }
}
