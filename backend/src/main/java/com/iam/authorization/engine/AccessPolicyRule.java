package com.iam.authorization.engine;

import java.util.Set;
import java.util.UUID;

/**
 * An enabled policy, compiled and ready to evaluate.
 *
 * @param applicationId limits the rule to one application, or null for all
 */
public record AccessPolicyRule(
        UUID id, String name, UUID applicationId, Effect effect, Set<String> actions, Condition condition) {

    public enum Effect {
        ALLOW,
        DENY
    }

    boolean appliesTo(AttributeSource attributes) {
        return actions.contains(attributes.action())
                && (applicationId == null || applicationId.toString().equals(attributes.applicationId()));
    }
}
