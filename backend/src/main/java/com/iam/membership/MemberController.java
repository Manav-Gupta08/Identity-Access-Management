package com.iam.membership;

import com.iam.authorization.Permissions;
import com.iam.authorization.RequiresPermission;
import com.iam.common.web.PageRequest;
import com.iam.common.web.PageResponse;
import com.iam.membership.MemberService.Description;
import com.iam.membership.Membership.Status;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/users")
@Tag(name = "Users")
class MemberController {

    private final MemberService members;
    private final MemberDirectory directory;

    MemberController(MemberService members, MemberDirectory directory) {
        this.members = members;
        this.directory = directory;
    }

    record CreateMember(
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank @Size(max = 120) String displayName,
            @Size(max = 120) String jobTitle,
            @Size(max = 120) String department,
            @Size(max = 30) Map<@Pattern(regexp = "[a-z][a-z0-9_]{0,39}") String, @Size(max = 200) String> attributes,
            @NotNull @Size(max = 50) Set<@NotNull UUID> roleIds) {}

    record UpdateMember(
            @Size(max = 120) String jobTitle,
            @Size(max = 120) String department,

            @Size(max = 30)
            Map<@Pattern(regexp = "[a-z][a-z0-9_]{0,39}") String, @Size(max = 200) String> attributes) {}

    record ReplaceRoles(@NotNull @Size(max = 50) Set<@NotNull UUID> roleIds) {}

    @GetMapping
    @RequiresPermission(Permissions.USERS_READ)
    PageResponse<MemberView> list(
            @RequestParam(required = false) @Size(max = 100) String search,
            @RequestParam(required = false) @Pattern(regexp = "ACTIVE|PENDING|SUSPENDED|DEACTIVATED") String status,
            @RequestParam(required = false) UUID roleId,
            @RequestParam(required = false) Boolean mfa,
            @RequestParam(required = false) String sort,
            @ParameterObject @Valid PageRequest page) {
        return directory.search(new MemberDirectory.Filter(search, status, roleId, mfa, sort), page);
    }

    @GetMapping("/{id}")
    @RequiresPermission(Permissions.USERS_READ)
    MemberView get(@PathVariable UUID id) {
        return directory.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @RequiresPermission(Permissions.USERS_CREATE)
    MemberView create(@Valid @RequestBody CreateMember request) {
        UUID id = members.create(
                request.email(),
                request.displayName(),
                new Description(request.jobTitle(), request.department(), request.attributes()),
                request.roleIds());
        return directory.get(id);
    }

    @PutMapping("/{id}")
    @RequiresPermission(Permissions.USERS_UPDATE)
    MemberView update(@PathVariable UUID id, @Valid @RequestBody UpdateMember request) {
        return members.update(id, new Description(request.jobTitle(), request.department(), request.attributes()));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequiresPermission(value = Permissions.USERS_DISABLE, stepUp = true)
    void remove(@PathVariable UUID id) {
        members.remove(id);
    }

    @PutMapping("/{id}/roles")
    @RequiresPermission(value = Permissions.ROLES_ASSIGN, stepUp = true)
    MemberView replaceRoles(@PathVariable UUID id, @Valid @RequestBody ReplaceRoles request) {
        return members.replaceRoles(id, request.roleIds());
    }

    @PostMapping("/{id}/suspend")
    @RequiresPermission(Permissions.USERS_DISABLE)
    MemberView suspend(@PathVariable UUID id) {
        return members.changeStatus(id, Status.SUSPENDED);
    }

    @PostMapping("/{id}/deactivate")
    @RequiresPermission(Permissions.USERS_DISABLE)
    MemberView deactivate(@PathVariable UUID id) {
        return members.changeStatus(id, Status.DEACTIVATED);
    }

    @PostMapping("/{id}/activate")
    @RequiresPermission(Permissions.USERS_DISABLE)
    MemberView activate(@PathVariable UUID id) {
        return members.changeStatus(id, Status.ACTIVE);
    }

    @PostMapping("/{id}/unlock")
    @RequiresPermission(Permissions.USERS_UPDATE)
    MemberView unlock(@PathVariable UUID id) {
        return members.unlock(id);
    }

    @PostMapping("/{id}/password-reset")
    @ResponseStatus(HttpStatus.ACCEPTED)
    @RequiresPermission(Permissions.USERS_UPDATE)
    void sendPasswordReset(@PathVariable UUID id) {
        members.sendPasswordReset(id);
    }

    @PostMapping("/{id}/require-password-change")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequiresPermission(Permissions.USERS_UPDATE)
    void requirePasswordChange(@PathVariable UUID id) {
        members.requirePasswordChange(id);
    }
}
