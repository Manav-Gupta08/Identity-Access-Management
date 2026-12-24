package com.iam.organization;

import com.iam.authorization.Permissions;
import com.iam.authorization.RequiresPermission;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Always acts on the organization of the current session; there is no ID to tamper with. */
@RestController
@RequestMapping("/api/v1/organization")
@Tag(name = "Organization")
class OrganizationController {

    private final OrganizationService organizations;

    OrganizationController(OrganizationService organizations) {
        this.organizations = organizations;
    }

    record UpdateOrganization(@NotBlank @Size(max = 120) String name) {}

    @GetMapping
    @RequiresPermission(Permissions.ORGANIZATION_READ)
    OrganizationService.Details get() {
        return organizations.details();
    }

    @PatchMapping
    @RequiresPermission(Permissions.ORGANIZATION_UPDATE)
    OrganizationService.Details update(@Valid @RequestBody UpdateOrganization request) {
        return organizations.rename(request.name());
    }
}
