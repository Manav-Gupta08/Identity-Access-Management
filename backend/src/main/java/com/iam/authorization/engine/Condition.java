package com.iam.authorization.engine;

import java.util.List;

/** A parsed policy condition. */
public sealed interface Condition {

    boolean matches(AttributeSource attributes);

    record All(List<Condition> conditions) implements Condition {
        @Override
        public boolean matches(AttributeSource attributes) {
            return conditions.stream().allMatch(condition -> condition.matches(attributes));
        }
    }

    record Any(List<Condition> conditions) implements Condition {
        @Override
        public boolean matches(AttributeSource attributes) {
            return conditions.stream().anyMatch(condition -> condition.matches(attributes));
        }
    }

    record Not(Condition condition) implements Condition {
        @Override
        public boolean matches(AttributeSource attributes) {
            return !condition.matches(attributes);
        }
    }

    record Compare(String attribute, Operator operator, Object value) implements Condition {
        @Override
        public boolean matches(AttributeSource attributes) {
            return operator.test(attributes.get(attribute), value);
        }
    }
}
