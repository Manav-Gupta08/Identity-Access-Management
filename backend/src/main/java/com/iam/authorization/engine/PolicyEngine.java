package com.iam.authorization.engine;

import com.iam.authorization.engine.AccessPolicyRule.Effect;
import java.util.ArrayList;
import java.util.List;

/**
 * Decides access from fixed baseline requirements plus the organization's own policies.
 *
 * <ol>
 *   <li>Every baseline requirement must hold.
 *   <li>A matching DENY policy always wins.
 *   <li>If ALLOW policies cover the resource, at least one must match.
 * </ol>
 *
 * The engine is a pure function of its inputs, which is what lets administrators simulate a decision safely.
 */
public final class PolicyEngine {

    private PolicyEngine() {}

    /** @param decidingPolicy what settled a refusal, or null when access was allowed */
    public record Outcome(boolean allowed, String decidingPolicy, List<Check> checks) {}

    /** One evaluated step, for explaining the decision. */
    public record Check(String name, boolean passed) {}

    public static Outcome evaluateApplicationAccess(ApplicationAccessRequest request, List<AccessPolicyRule> rules) {
        List<Check> checks = new ArrayList<>();
        checks.add(new Check("organization_active", request.organizationActive()));
        checks.add(new Check("account_active", request.accountActive()));
        checks.add(new Check("membership_active", request.membershipActive()));
        checks.add(new Check("application_enabled", request.applicationEnabled()));
        checks.add(new Check(
                "role_assigned",
                !request.assignmentRequired() || !request.applicationRoles().isEmpty()));
        checks.add(new Check("assurance_level", request.assuranceLevel() >= request.requiredAssuranceLevel()));
        checks.add(new Check(
                "authentication_method",
                request.allowedAuthMethods().isEmpty()
                        || request.authMethods().stream().anyMatch(request.allowedAuthMethods()::contains)));
        for (Check check : checks) {
            if (!check.passed()) {
                return new Outcome(false, check.name(), List.copyOf(checks));
            }
        }
        return evaluate(rules, AttributeSource.forApplication(request), checks, true);
    }

    /** Applies only DENY policies; for management operations, holding the permission is what allows them. */
    public static Outcome evaluateDenials(List<AccessPolicyRule> rules, AttributeSource attributes) {
        return evaluate(rules, attributes, new ArrayList<>(), false);
    }

    private static Outcome evaluate(
            List<AccessPolicyRule> rules, AttributeSource attributes, List<Check> checks, boolean honourAllow) {
        boolean allowPolicyExists = false;
        boolean allowPolicyMatched = false;
        for (AccessPolicyRule rule : rules) {
            if (!rule.appliesTo(attributes)) {
                continue;
            }
            boolean matched = rule.condition().matches(attributes);
            if (rule.effect() == Effect.DENY) {
                checks.add(new Check("deny:" + rule.name(), !matched));
                if (matched) {
                    return new Outcome(false, rule.name(), List.copyOf(checks));
                }
            } else if (honourAllow) {
                checks.add(new Check("allow:" + rule.name(), matched));
                allowPolicyExists = true;
                allowPolicyMatched |= matched;
            }
        }
        if (allowPolicyExists && !allowPolicyMatched) {
            return new Outcome(false, "no_allow_policy_matched", List.copyOf(checks));
        }
        return new Outcome(true, null, List.copyOf(checks));
    }
}
