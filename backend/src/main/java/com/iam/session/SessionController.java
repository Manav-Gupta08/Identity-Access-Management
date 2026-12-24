package com.iam.session;

import com.iam.authorization.Permissions;
import com.iam.authorization.RequiresPermission;
import com.iam.authorization.SelfService;
import com.iam.common.security.AccessContext;
import com.iam.common.security.CurrentAccess;
import com.iam.common.web.PageRequest;
import com.iam.common.web.PageResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
@Tag(name = "Sessions")
class SessionController {

    private final SessionAdministration administration;
    private final SessionService sessions;

    SessionController(SessionAdministration administration, SessionService sessions) {
        this.administration = administration;
        this.sessions = sessions;
    }

    record RevokedCount(int revoked) {}

    @GetMapping("/me/sessions")
    @SelfService
    List<SessionView> mine() {
        AccessContext access = CurrentAccess.requireUser();
        return sessions.listForUser(access.actorId(), access.sessionId());
    }

    @DeleteMapping("/me/sessions/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @SelfService
    void revokeMine(@PathVariable UUID id) {
        administration.revokeOwn(id);
    }

    /** Signs out everywhere except here. */
    @DeleteMapping("/me/sessions")
    @SelfService
    RevokedCount revokeOthers() {
        return new RevokedCount(administration.revokeOthers());
    }

    @GetMapping("/sessions")
    @RequiresPermission(Permissions.SESSIONS_READ)
    PageResponse<SessionView> list(
            @RequestParam(required = false) @Size(max = 100) String search, @ParameterObject @Valid PageRequest page) {
        AccessContext access = CurrentAccess.require();
        return sessions.listForOrganization(access.organizationId(), search, page, access.sessionId());
    }

    @DeleteMapping("/sessions/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequiresPermission(Permissions.SESSIONS_REVOKE)
    void revoke(@PathVariable UUID id) {
        administration.revoke(id);
    }

    @GetMapping("/users/{id}/sessions")
    @RequiresPermission(Permissions.SESSIONS_READ)
    List<SessionView> ofMember(@PathVariable UUID id) {
        AccessContext access = CurrentAccess.require();
        return sessions.listForMember(access.organizationId(), id, access.sessionId());
    }

    @DeleteMapping("/users/{id}/sessions")
    @RequiresPermission(Permissions.SESSIONS_REVOKE)
    RevokedCount revokeAllOfMember(@PathVariable UUID id) {
        return new RevokedCount(administration.revokeAllOfMember(id));
    }
}
