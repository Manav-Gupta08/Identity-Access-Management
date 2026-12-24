package com.iam.insight;

import com.iam.audit.AuditEventType;
import com.iam.audit.AuditEventType.Category;
import com.iam.audit.AuditEventType.Result;
import com.iam.audit.AuditEventType.Severity;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.format.annotation.DateTimeFormat.ISO;

/** Conditions for the audit log. Anything left out matches everything. */
record EventFilter(
        @DateTimeFormat(iso = ISO.DATE_TIME) Instant from,
        @DateTimeFormat(iso = ISO.DATE_TIME) Instant to,
        Category category,
        AuditEventType type,
        Result result,
        Severity severity,
        UUID actorId,
        @Size(max = 100) String search) {}
