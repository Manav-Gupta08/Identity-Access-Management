package com.iam.insight;

import com.iam.authorization.Permissions;
import com.iam.authorization.RequiresPermission;
import com.iam.authorization.SelfService;
import com.iam.common.security.CurrentAccess;
import com.iam.common.web.CursorPage;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.io.IOException;
import java.time.Instant;
import java.util.UUID;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.format.annotation.DateTimeFormat.ISO;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
@Tag(name = "Audit")
class EventController {

    private static final String PAGE_SIZE = "50";

    private final EventQueries events;
    private final AuditExport export;

    EventController(EventQueries events, AuditExport export) {
        this.events = events;
        this.export = export;
    }

    @GetMapping("/audit-events")
    @RequiresPermission(Permissions.AUDIT_READ)
    CursorPage<AuditEventView> audit(
            @ParameterObject @Valid EventFilter filter,
            @RequestParam(required = false) @Size(max = 200) String cursor,
            @RequestParam(defaultValue = PAGE_SIZE) @Min(1) @Max(200) int limit) {
        return events.audit(filter, EventCursor.decode(cursor), limit);
    }

    @GetMapping("/audit-events/export")
    @RequiresPermission(value = Permissions.AUDIT_EXPORT, stepUp = true)
    void export(
            @ParameterObject @Valid EventFilter filter,
            @RequestParam(defaultValue = "CSV") AuditExport.Format format,
            HttpServletResponse response)
            throws IOException {
        response.setContentType(format.mediaType());
        response.setHeader(
                HttpHeaders.CONTENT_DISPOSITION,
                ContentDisposition.attachment()
                        .filename(format.fileName())
                        .build()
                        .toString());
        export.write(filter, format, response.getWriter());
    }

    @GetMapping("/authentication-events")
    @RequiresPermission(Permissions.AUDIT_READ)
    CursorPage<AuthenticationEventView> authentication(
            @RequestParam(required = false) @DateTimeFormat(iso = ISO.DATE_TIME) Instant from,
            @RequestParam(required = false) @DateTimeFormat(iso = ISO.DATE_TIME) Instant to,
            @RequestParam(required = false) @Pattern(regexp = "SUCCESS|FAILURE") String result,
            @RequestParam(required = false) UUID userId,
            @RequestParam(required = false) @Size(max = 100) String search,
            @RequestParam(required = false) @Size(max = 200) String cursor,
            @RequestParam(defaultValue = PAGE_SIZE) @Min(1) @Max(200) int limit) {
        return events.authentication(from, to, result, userId, search, EventCursor.decode(cursor), limit);
    }

    @GetMapping("/users/{id}/activity")
    @RequiresPermission(Permissions.AUDIT_READ)
    CursorPage<AuditEventView> memberActivity(
            @PathVariable UUID id,
            @RequestParam(required = false) @Size(max = 200) String cursor,
            @RequestParam(defaultValue = PAGE_SIZE) @Min(1) @Max(200) int limit) {
        return events.involving(id, EventCursor.decode(cursor), limit);
    }

    /** A person's own sign-ins, so they can spot one that was not theirs. */
    @GetMapping("/me/sign-ins")
    @SelfService
    CursorPage<AuthenticationEventView> mySignIns(
            @RequestParam(required = false) @Size(max = 200) String cursor,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int limit) {
        UUID userId = CurrentAccess.requireUser().actorId();
        return events.authentication(null, null, null, userId, null, EventCursor.decode(cursor), limit);
    }
}
