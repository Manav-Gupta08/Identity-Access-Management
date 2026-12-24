package com.iam.authorization.engine;

import com.iam.common.error.ApiException;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Turns the JSON form of a condition into an evaluable tree, rejecting anything it does not recognise so that a
 * misspelt attribute fails when the policy is saved instead of silently never matching.
 */
public final class ConditionParser {

    private static final int MAX_DEPTH = 6;
    private static final int MAX_NODES = 60;
    private static final int MAX_LIST = 200;

    private int nodes;

    private ConditionParser() {}

    public static Condition parse(Map<String, Object> json) {
        return new ConditionParser().parse(json, 1);
    }

    private Condition parse(Object raw, int depth) {
        if (!(raw instanceof Map<?, ?> node)) {
            throw invalid("Each condition must be an object");
        }
        if (depth > MAX_DEPTH || ++nodes > MAX_NODES) {
            throw invalid("The condition is too complex");
        }
        if (node.containsKey("all")) {
            return new Condition.All(children(node, "all", depth));
        }
        if (node.containsKey("any")) {
            return new Condition.Any(children(node, "any", depth));
        }
        if (node.containsKey("not")) {
            requireOnly(node, "not");
            return new Condition.Not(parse(node.get("not"), depth + 1));
        }
        return compare(node);
    }

    private List<Condition> children(Map<?, ?> node, String key, int depth) {
        requireOnly(node, key);
        if (!(node.get(key) instanceof List<?> list) || list.isEmpty()) {
            throw invalid("'" + key + "' needs at least one condition");
        }
        return list.stream().map(child -> parse(child, depth + 1)).toList();
    }

    private static Condition compare(Map<?, ?> node) {
        if (!(node.get("attribute") instanceof String attribute) || !(node.get("operator") instanceof String name)) {
            throw invalid("A comparison needs an attribute, an operator and a value");
        }
        if (!AttributeSource.isKnown(attribute)) {
            throw invalid("Unknown attribute '" + attribute + "'");
        }
        Operator operator;
        try {
            operator = Operator.valueOf(name.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw invalid("Unknown operator '" + name + "'");
        }
        Object value = node.get("value");
        if (value instanceof List<?> list && list.size() > MAX_LIST) {
            throw invalid("Lists are limited to " + MAX_LIST + " values");
        }
        String problem = operator.rejects(value);
        if (problem != null) {
            throw invalid("Operator '" + name + "' " + problem);
        }
        return new Condition.Compare(attribute, operator, value);
    }

    private static void requireOnly(Map<?, ?> node, String key) {
        if (node.size() != 1) {
            throw invalid("'" + key + "' cannot be combined with other members");
        }
    }

    private static ApiException invalid(String message) {
        return ApiException.invalid("conditions", message);
    }
}
