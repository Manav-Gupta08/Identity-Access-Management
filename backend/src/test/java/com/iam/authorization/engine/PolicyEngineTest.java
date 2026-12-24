package com.iam.authorization.engine;

import static org.assertj.core.api.Assertions.assertThat;

import com.iam.authorization.engine.AccessPolicyRule.Effect;
import com.iam.authorization.engine.PolicyEngine.Outcome;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PolicyEngineTest {

    private static final UUID APPLICATION = UUID.randomUUID();
    private static final Condition ALWAYS = condition("user.email", "EQUALS", "ada@example.test");
    private static final Condition NEVER = condition("user.email", "EQUALS", "nobody@example.test");

    /** A request that passes every baseline check, with single facts changed per test. */
    private static final class Request {
        private boolean organizationActive = true;
        private boolean accountActive = true;
        private boolean membershipActive = true;
        private boolean applicationEnabled = true;
        private boolean assignmentRequired;
        private Set<String> applicationRoles = Set.of();
        private int requiredLevel = 1;
        private Set<String> allowedMethods = Set.of();

        ApplicationAccessRequest build() {
            return new ApplicationAccessRequest(
                    UUID.randomUUID(),
                    "acme",
                    organizationActive,
                    UUID.randomUUID(),
                    "ada@example.test",
                    accountActive,
                    membershipActive,
                    "Engineer",
                    "Research",
                    Map.of("clearance", "high"),
                    Set.of("MEMBER"),
                    APPLICATION,
                    "Payroll",
                    "WEB",
                    applicationEnabled,
                    assignmentRequired,
                    applicationRoles,
                    requiredLevel,
                    allowedMethods,
                    1,
                    Set.of("PASSWORD"),
                    "203.0.113.7",
                    Instant.EPOCH);
        }
    }

    private static Condition condition(String attribute, String operator, Object value) {
        return ConditionParser.parse(Map.of("attribute", attribute, "operator", operator, "value", value));
    }

    private static AccessPolicyRule rule(String name, Effect effect, UUID application, Condition condition) {
        return new AccessPolicyRule(
                UUID.randomUUID(), name, application, effect, Set.of(AttributeSource.APPLICATION_ACCESS), condition);
    }

    private static Outcome decide(Request request, AccessPolicyRule... rules) {
        return PolicyEngine.evaluateApplicationAccess(request.build(), List.of(rules));
    }

    @Test
    void allowsWhenTheBaselineHoldsAndNoPolicyObjects() {
        assertThat(decide(new Request()).allowed()).isTrue();
    }

    @Test
    void namesTheBaselineCheckThatFailed() {
        Request suspended = new Request();
        suspended.organizationActive = false;
        assertThat(decide(suspended).decidingPolicy()).isEqualTo("organization_active");

        Request disabledUser = new Request();
        disabledUser.accountActive = false;
        assertThat(decide(disabledUser).decidingPolicy()).isEqualTo("account_active");

        Request formerMember = new Request();
        formerMember.membershipActive = false;
        assertThat(decide(formerMember).decidingPolicy()).isEqualTo("membership_active");

        Request disabledApplication = new Request();
        disabledApplication.applicationEnabled = false;
        assertThat(decide(disabledApplication).decidingPolicy()).isEqualTo("application_enabled");

        Request weakSignIn = new Request();
        weakSignIn.requiredLevel = 2;
        assertThat(decide(weakSignIn).decidingPolicy()).isEqualTo("assurance_level");

        Request wrongMethod = new Request();
        wrongMethod.allowedMethods = Set.of("PASSKEY");
        assertThat(decide(wrongMethod).decidingPolicy()).isEqualTo("authentication_method");
    }

    @Test
    void requiresAnAssignmentOnlyWhereConfigured() {
        Request request = new Request();
        request.assignmentRequired = true;
        assertThat(decide(request).decidingPolicy()).isEqualTo("role_assigned");

        request.applicationRoles = Set.of("ACCOUNTANT");
        assertThat(decide(request).allowed()).isTrue();
    }

    @Test
    void denyWinsOverAllow() {
        Outcome outcome = decide(
                new Request(),
                rule("Everyone", Effect.ALLOW, null, ALWAYS),
                rule("Not Ada", Effect.DENY, null, ALWAYS));

        assertThat(outcome.allowed()).isFalse();
        assertThat(outcome.decidingPolicy()).isEqualTo("Not Ada");
    }

    @Test
    void oneMatchingAllowPolicyIsEnoughButOneIsNeeded() {
        AccessPolicyRule matching = rule("Ada", Effect.ALLOW, null, ALWAYS);
        AccessPolicyRule other = rule("Nobody", Effect.ALLOW, null, NEVER);

        assertThat(decide(new Request(), other, matching).allowed()).isTrue();
        assertThat(decide(new Request(), other).decidingPolicy()).isEqualTo("no_allow_policy_matched");
    }

    @Test
    void ignoresPoliciesForOtherApplications() {
        assertThat(decide(new Request(), rule("Elsewhere", Effect.DENY, UUID.randomUUID(), ALWAYS))
                        .allowed())
                .isTrue();
        assertThat(decide(new Request(), rule("Here", Effect.DENY, APPLICATION, ALWAYS))
                        .allowed())
                .isFalse();
    }

    @Test
    void policiesCannotLiftABaselineRequirement() {
        Request request = new Request();
        request.accountActive = false;

        assertThat(decide(request, rule("Everyone", Effect.ALLOW, null, ALWAYS)).allowed())
                .isFalse();
    }
}
