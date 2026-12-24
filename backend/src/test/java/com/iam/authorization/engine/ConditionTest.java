package com.iam.authorization.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.iam.common.error.ApiException;
import java.time.Instant;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

class ConditionTest {

    private static AttributeSource at(String time) {
        return AttributeSource.forApplication(new ApplicationAccessRequest(
                UUID.randomUUID(),
                "acme",
                true,
                UUID.randomUUID(),
                "Ada@Example.test",
                true,
                true,
                "Engineer",
                null,
                Map.of("clearance", "high"),
                Set.of("MEMBER", "VIEWER"),
                UUID.randomUUID(),
                "Payroll",
                "WEB",
                true,
                false,
                Set.of(),
                1,
                Set.of(),
                1,
                Set.of("PASSWORD"),
                "203.0.113.7",
                Instant.EPOCH.plusSeconds(LocalTime.parse(time).toSecondOfDay())));
    }

    private static Map<String, Object> compare(String attribute, String operator, Object value) {
        return Map.of("attribute", attribute, "operator", operator, "value", value);
    }

    static Stream<Arguments> comparisons() {
        return Stream.of(
                Arguments.of("user.email", "EQUALS", "ada@example.test", true),
                Arguments.of("user.email_domain", "EQUALS", "example.test", true),
                Arguments.of("user.job_title", "NOT_EQUALS", "Manager", true),
                Arguments.of("user.job_title", "IN", List.of("Manager", "engineer"), true),
                Arguments.of("user.job_title", "NOT_IN", List.of("Engineer"), false),
                Arguments.of("user.roles", "CONTAINS", "VIEWER", true),
                Arguments.of("user.roles", "CONTAINS", "VIEW", false),
                Arguments.of("resource.name", "STARTS_WITH", "Pay", true),
                Arguments.of("user.attributes.clearance", "EQUALS", "high", true),
                Arguments.of("user.attributes.missing", "EQUALS", "high", false),
                Arguments.of("user.department", "EQUALS", "Sales", false),
                Arguments.of("user.department", "NOT_EQUALS", "Sales", true),
                Arguments.of("environment.assurance_level", "AT_LEAST", 2, false),
                Arguments.of("environment.assurance_level", "AT_MOST", 1, true),
                Arguments.of("environment.ip", "IP_IN_RANGE", List.of("10.0.0.0/8", "203.0.113.0/24"), true),
                Arguments.of("environment.ip", "IP_IN_RANGE", List.of("2001:db8::/32"), false));
    }

    @ParameterizedTest
    @MethodSource("comparisons")
    void compares(String attribute, String operator, Object value, boolean expected) {
        assertThat(ConditionParser.parse(compare(attribute, operator, value)).matches(at("12:00")))
                .isEqualTo(expected);
    }

    @Test
    void timeWindowsMayCrossMidnight() {
        Condition office =
                ConditionParser.parse(compare("environment.time", "TIME_BETWEEN", List.of("09:00", "17:00")));
        Condition night = ConditionParser.parse(compare("environment.time", "TIME_BETWEEN", List.of("22:00", "06:00")));

        assertThat(office.matches(at("09:00"))).isTrue();
        assertThat(office.matches(at("17:00"))).isFalse();
        assertThat(night.matches(at("23:30"))).isTrue();
        assertThat(night.matches(at("05:59"))).isTrue();
        assertThat(night.matches(at("12:00"))).isFalse();
    }

    @Test
    void combinesConditions() {
        Map<String, Object> yes = compare("user.job_title", "EQUALS", "Engineer");
        Map<String, Object> no = compare("user.job_title", "EQUALS", "Manager");

        assertThat(ConditionParser.parse(Map.of("all", List.of(yes, no))).matches(at("12:00")))
                .isFalse();
        assertThat(ConditionParser.parse(Map.of("any", List.of(yes, no))).matches(at("12:00")))
                .isTrue();
        assertThat(ConditionParser.parse(Map.of("not", no)).matches(at("12:00")))
                .isTrue();
    }

    static Stream<Map<String, Object>> malformed() {
        Map<String, Object> valid = compare("user.email", "EQUALS", "x");
        return Stream.of(
                Map.of(),
                compare("user.emial", "EQUALS", "x"),
                compare("user.attributes.", "EQUALS", "x"),
                compare("user.email", "RESEMBLES", "x"),
                compare("user.email", "EQUALS", List.of("x")),
                compare("user.email", "IN", "x"),
                compare("environment.ip", "IP_IN_RANGE", List.of("300.1.1.1/8")),
                compare("environment.time", "TIME_BETWEEN", List.of("9am", "5pm")),
                compare("environment.assurance_level", "AT_LEAST", "two"),
                Map.of("all", List.of()),
                Map.of("all", List.of(valid), "any", List.of(valid)),
                Map.of("not", "x"));
    }

    @ParameterizedTest
    @MethodSource("malformed")
    void rejectsWhatItDoesNotUnderstand(Map<String, Object> json) {
        assertThatThrownBy(() -> ConditionParser.parse(json)).isInstanceOf(ApiException.class);
    }

    @ParameterizedTest
    @ValueSource(ints = {7, 50})
    void limitsNesting(int depth) {
        Map<String, Object> nested = compare("user.email", "EQUALS", "x");
        for (int i = 0; i < depth; i++) {
            nested = Map.of("not", nested);
        }
        Map<String, Object> tooDeep = nested;

        assertThatThrownBy(() -> ConditionParser.parse(tooDeep)).hasMessageContaining("too complex");
    }
}
