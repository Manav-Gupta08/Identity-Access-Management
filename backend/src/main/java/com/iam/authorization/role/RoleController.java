package com.iam.authorization.role;

import com.iam.authorization.Permissions;
import com.iam.authorization.RequiresPermission;
import com.iam.authorization.role.RoleService.Definition;
import com.iam.authorization.role.RoleService.PermissionView;
import com.iam.authorization.role.RoleService.RoleMember;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Set;
import java.util.UUID;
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
@RequestMapping("/api/v1")
@Tag(name = "Roles")
class RoleController {

    private final RoleService roles;

    RoleController(RoleService roles) {
        this.roles = roles;
    }

    record CreateRole(
            UUID applicationId,

            @NotNull
            @Pattern(regexp = "[A-Z][A-Z0-9_]{1,63}", message = "must be uppercase letters, digits and underscores")
            String key,

            @NotBlank @Size(max = 120) String name,
            @Size(max = 500) String description,
            UUID parentRoleId,
            @NotNull @Size(max = 200) Set<String> permissions) {}

    record UpdateRole(
            @NotBlank @Size(max = 120) String name,
            @Size(max = 500) String description,
            UUID parentRoleId,
            @NotNull @Size(max = 200) Set<String> permissions,
            @NotNull Long version) {}

    /** Without an application ID this lists organization roles, including the built-in ones. */
    @GetMapping("/roles")
    @RequiresPermission(Permissions.ROLES_READ)
    List<RoleView> list(@RequestParam(required = false) UUID applicationId) {
        return roles.list(applicationId);
    }

    @GetMapping("/roles/{id}")
    @RequiresPermission(Permissions.ROLES_READ)
    RoleView get(@PathVariable UUID id) {
        return roles.get(id);
    }

    @GetMapping("/roles/{id}/members")
    @RequiresPermission(Permissions.ROLES_READ)
    List<RoleMember> members(@PathVariable UUID id) {
        return roles.members(id);
    }

    @PostMapping("/roles")
    @ResponseStatus(HttpStatus.CREATED)
    @RequiresPermission(value = Permissions.ROLES_MANAGE, stepUp = true)
    RoleView create(@Valid @RequestBody CreateRole request) {
        return roles.create(new Definition(
                request.applicationId(),
                request.key(),
                request.name(),
                request.description(),
                request.parentRoleId(),
                request.permissions()));
    }

    @PutMapping("/roles/{id}")
    @RequiresPermission(value = Permissions.ROLES_MANAGE, stepUp = true)
    RoleView update(@PathVariable UUID id, @Valid @RequestBody UpdateRole request) {
        return roles.update(
                id,
                new Definition(
                        null,
                        null,
                        request.name(),
                        request.description(),
                        request.parentRoleId(),
                        request.permissions()),
                request.version());
    }

    @DeleteMapping("/roles/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequiresPermission(value = Permissions.ROLES_MANAGE, stepUp = true)
    void delete(@PathVariable UUID id) {
        roles.delete(id);
    }

    @GetMapping("/permissions")
    @RequiresPermission(Permissions.ROLES_READ)
    List<PermissionView> permissions(@RequestParam(required = false) UUID applicationId) {
        return roles.permissions(applicationId);
    }
}
