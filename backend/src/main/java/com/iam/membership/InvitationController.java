package com.iam.membership;

import com.iam.authorization.Permissions;
import com.iam.authorization.RequiresPermission;
import com.iam.membership.InvitationService.InvitationView;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/invitations")
@Tag(name = "Invitations")
class InvitationController {

    private final InvitationService invitations;

    InvitationController(InvitationService invitations) {
        this.invitations = invitations;
    }

    record Invite(
            @NotBlank @Email @Size(max = 254) String email,
            @NotNull @Size(max = 50) Set<@NotNull UUID> roleIds) {}

    @GetMapping
    @RequiresPermission(Permissions.USERS_READ)
    List<InvitationView> list() {
        return invitations.list();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @RequiresPermission(Permissions.USERS_INVITE)
    InvitationView invite(@Valid @RequestBody Invite request) {
        return invitations.invite(request.email(), request.roleIds());
    }

    @PostMapping("/{id}/resend")
    @RequiresPermission(Permissions.USERS_INVITE)
    InvitationView resend(@PathVariable UUID id) {
        return invitations.resend(id);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequiresPermission(Permissions.USERS_INVITE)
    void revoke(@PathVariable UUID id) {
        invitations.revoke(id);
    }
}
