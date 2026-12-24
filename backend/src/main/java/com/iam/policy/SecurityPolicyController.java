package com.iam.policy;

import com.iam.authorization.Permissions;
import com.iam.authorization.RequiresPermission;
import com.iam.common.security.CurrentAccess;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/security-policy")
@Tag(name = "Security policy")
class SecurityPolicyController {

    private final SecurityPolicyService policies;

    SecurityPolicyController(SecurityPolicyService policies) {
        this.policies = policies;
    }

    @GetMapping
    @RequiresPermission(Permissions.POLICIES_READ)
    SecurityPolicySettings get() {
        return policies.settings(CurrentAccess.require().organizationId());
    }

    @PutMapping
    @RequiresPermission(value = Permissions.POLICIES_MANAGE, stepUp = true)
    SecurityPolicySettings update(@Valid @RequestBody SecurityPolicySettings settings) {
        return policies.update(settings);
    }
}
