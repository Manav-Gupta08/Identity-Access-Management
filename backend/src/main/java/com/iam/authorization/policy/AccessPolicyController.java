package com.iam.authorization.policy;

import com.iam.authorization.Permissions;
import com.iam.authorization.RequiresPermission;
import com.iam.authorization.engine.AccessPolicyRule.Effect;
import com.iam.authorization.engine.AttributeSource;
import com.iam.authorization.engine.Operator;
import com.iam.authorization.policy.AccessPolicyService.Definition;
import com.iam.authorization.policy.AccessPolicyService.PolicyView;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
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
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/access-policies")
@Tag(name = "Access policies")
class AccessPolicyController {

    private final AccessPolicyService policies;

    AccessPolicyController(AccessPolicyService policies) {
        this.policies = policies;
    }

    record SavePolicy(
            @NotBlank @Size(max = 120) String name,
            @Size(max = 500) String description,
            @NotNull Effect effect,
            UUID applicationId,
            @NotEmpty @Size(max = 50) Set<@NotBlank String> actions,
            @NotEmpty Map<String, Object> conditions,
            boolean enabled,
            Long version) {

        Definition definition() {
            return new Definition(name, description, effect, applicationId, actions, conditions, enabled);
        }
    }

    record Vocabulary(List<String> attributes, List<String> operators) {}

    @GetMapping
    @RequiresPermission(Permissions.POLICIES_READ)
    List<PolicyView> list() {
        return policies.list();
    }

    /** What a condition can refer to, for building an editor. */
    @GetMapping("/vocabulary")
    @RequiresPermission(Permissions.POLICIES_READ)
    Vocabulary vocabulary() {
        return new Vocabulary(
                AttributeSource.NAMES,
                Arrays.stream(Operator.values()).map(Enum::name).toList());
    }

    @GetMapping("/{id}")
    @RequiresPermission(Permissions.POLICIES_READ)
    PolicyView get(@PathVariable UUID id) {
        return policies.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @RequiresPermission(value = Permissions.POLICIES_MANAGE, stepUp = true)
    PolicyView create(@Valid @RequestBody SavePolicy request) {
        return policies.create(request.definition());
    }

    @PutMapping("/{id}")
    @RequiresPermission(value = Permissions.POLICIES_MANAGE, stepUp = true)
    PolicyView update(@PathVariable UUID id, @Valid @RequestBody SavePolicy request) {
        return policies.update(id, request.definition(), request.version() == null ? -1 : request.version());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequiresPermission(value = Permissions.POLICIES_MANAGE, stepUp = true)
    void delete(@PathVariable UUID id) {
        policies.delete(id);
    }
}
