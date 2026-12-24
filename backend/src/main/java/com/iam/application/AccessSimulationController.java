package com.iam.application;

import com.iam.application.ApplicationAccess.Circumstances;
import com.iam.application.ApplicationAccess.Facts;
import com.iam.authorization.Permissions;
import com.iam.authorization.RequiresPermission;
import com.iam.authorization.engine.PolicyEngine.Outcome;
import com.iam.common.error.ApiException;
import com.iam.common.security.CurrentAccess;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Clock;
import java.util.Set;
import java.util.UUID;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Lets administrators ask "would this person get in?" and see which rule decides. Uses the live engine and data. */
@RestController
@RequestMapping("/api/v1/access-policies/evaluate")
@Tag(name = "Access policies")
class AccessSimulationController {

    private final ApplicationAccess access;
    private final Clock clock;

    AccessSimulationController(ApplicationAccess access, Clock clock) {
        this.access = access;
        this.clock = clock;
    }

    record Simulation(
            @NotNull UUID userId,
            @NotNull UUID applicationId,
            @Min(1) @Max(2) int assuranceLevel,
            @NotNull @Size(max = 4) Set<@Pattern(regexp = "PASSWORD|TOTP|RECOVERY_CODE|PASSKEY") String> authMethods,

            @Size(max = 45) @Pattern(regexp = "[0-9a-fA-F.:]*", message = "must be an IP address")
            String ipAddress) {}

    @PostMapping
    @RequiresPermission(Permissions.POLICIES_READ)
    Outcome evaluate(@Valid @RequestBody Simulation request) {
        Facts facts = access.facts(CurrentAccess.require().organizationId(), request.applicationId(), request.userId())
                .filter(found ->
                        found.membershipActive() || !found.organizationRoles().isEmpty())
                .orElseThrow(() -> ApiException.notFound("Member or application"));
        String ip = request.ipAddress() == null || request.ipAddress().isBlank() ? null : request.ipAddress();
        return access.evaluate(
                facts, new Circumstances(request.assuranceLevel(), request.authMethods(), ip, clock.instant()));
    }
}
