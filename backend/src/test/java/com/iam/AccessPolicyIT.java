package com.iam;

import static org.assertj.core.api.Assertions.assertThat;

import com.iam.support.Browser;
import com.iam.support.OAuthIntegrationTest;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

class AccessPolicyIT extends OAuthIntegrationTest {

    private Tenant tenant;
    private Browser owner;
    private Person member;
    private App app;

    @BeforeEach
    void application() {
        tenant = newTenant();
        owner = tenant.owner().browser();
        member = newMember(tenant, "MEMBER");
        app = newWebApp(tenant);
    }

    private static Map<String, Object> policy(String name, String effect, String action, Map<String, Object> when) {
        Map<String, Object> policy = new HashMap<>();
        policy.put("name", name);
        policy.put("effect", effect);
        policy.put("actions", List.of(action));
        policy.put("conditions", when);
        policy.put("enabled", true);
        return policy;
    }

    private static Map<String, Object> department(String operator, String value) {
        return Map.of("attribute", "user.department", "operator", operator, "value", value);
    }

    private void moveTo(String department) {
        owner.put("/api/v1/users/" + member.id(), Map.of("department", department))
                .expect(200);
    }

    @Test
    void aDenyPolicyStopsSignInAndRefreshAtOnce() {
        moveTo("Contractors");
        String refreshToken = redeem(app, code(member.browser(), app, "openid offline_access"))
                .expect(200)
                .text("refresh_token");

        owner.post(
                        "/api/v1/access-policies",
                        policy("No contractors", "DENY", "application.access", department("EQUALS", "Contractors")))
                .expect(201);

        assertThat(refresh(app, refreshToken).text("error")).isEqualTo("invalid_grant");
        assertThat(redirectParameters(authorize(member.browser(), authorizationRequest(app, "openid"))))
                .containsEntry("error", "access_denied");
        assertThat(redirectParameters(authorize(owner, authorizationRequest(app, "openid"))))
                .as("someone the policy does not match")
                .containsKey("code");
    }

    @Test
    void anAllowPolicyNarrowsAccessToThoseItMatches() {
        Map<String, Object> policy = policy("Finance only", "ALLOW", "application.access", department("IN", "Finance"));
        policy.put("conditions", Map.of("attribute", "user.department", "operator", "IN", "value", List.of("Finance")));
        policy.put("applicationId", app.id());
        owner.post("/api/v1/access-policies", policy).expect(201);

        assertThat(redirectParameters(authorize(member.browser(), authorizationRequest(app, "openid"))))
                .containsEntry("error", "access_denied");
        moveTo("Finance");
        assertThat(redirectParameters(authorize(member.browser(), authorizationRequest(app, "openid"))))
                .containsKey("code");
        assertThat(redirectParameters(authorize(member.browser(), authorizationRequest(newWebApp(tenant), "openid"))))
                .as("an application the policy does not cover")
                .containsKey("code");
    }

    @Test
    void managementActionsCanBeRestrictedByCircumstance() {
        owner.post(
                        "/api/v1/access-policies",
                        policy(
                                "Create users from the office",
                                "DENY",
                                "users.create",
                                Map.of(
                                        "not",
                                        Map.of(
                                                "attribute", "environment.ip",
                                                "operator", "IP_IN_RANGE",
                                                "value", List.of("203.0.113.0/24")))))
                .expect(201);
        Map<String, Object> person =
                Map.of("email", randomEmail(), "displayName", "New", "roleIds", List.of(roleId(tenant, "MEMBER")));

        assertThat(owner.post("/api/v1/users", person).code()).isEqualTo("access_denied");
        owner.from("203.0.113.9").post("/api/v1/users", person).expect(201);
    }

    @Test
    void simulationExplainsTheDecisionTheEngineWouldMake() {
        owner.post(
                        "/api/v1/access-policies",
                        policy("No contractors", "DENY", "application.access", department("EQUALS", "Contractors")))
                .expect(201);
        Map<String, Object> question = Map.of(
                "userId", member.id(),
                "applicationId", app.id(),
                "assuranceLevel", 1,
                "authMethods", List.of("PASSWORD"));
        assertThat(owner.post("/api/v1/access-policies/evaluate", question)
                        .expect(200)
                        .json()
                        .get("allowed")
                        .asBoolean())
                .isTrue();

        moveTo("Contractors");
        JsonNode outcome = owner.post("/api/v1/access-policies/evaluate", question)
                .expect(200)
                .json();

        assertThat(outcome.get("allowed").asBoolean()).isFalse();
        assertThat(outcome.get("decidingPolicy").asString()).isEqualTo("No contractors");
    }

    @Test
    void mistakesAreCaughtWhenSaving() {
        assertThat(owner.post(
                                "/api/v1/access-policies",
                                policy(
                                        "Typo",
                                        "DENY",
                                        "application.access",
                                        Map.of("attribute", "user.departmnt", "operator", "EQUALS", "value", "x")))
                        .code())
                .isEqualTo("validation_failed");
        assertThat(owner.post(
                                "/api/v1/access-policies",
                                policy("Unknown action", "DENY", "users.fly", department("EQUALS", "x")))
                        .code())
                .isEqualTo("validation_failed");
        assertThat(owner.post(
                                "/api/v1/access-policies",
                                policy("Lock-out", "DENY", "policies.manage", department("NOT_EQUALS", "x")))
                        .code())
                .as("a policy that would block undoing itself")
                .isEqualTo("validation_failed");
    }

    @Test
    void aStaleEditIsRefusedAndDisablingAPolicyLiftsIt() {
        moveTo("Contractors");
        Map<String, Object> policy =
                policy("No contractors", "DENY", "application.access", department("EQUALS", "Contractors"));
        JsonNode created =
                owner.post("/api/v1/access-policies", policy).expect(201).json();
        String path = "/api/v1/access-policies/" + created.get("id").asString();
        policy.put("enabled", false);
        policy.put("version", created.get("version").asLong());

        owner.put(path, policy).expect(200);

        assertThat(owner.put(path, policy).code()).isEqualTo("stale_version");
        assertThat(redirectParameters(authorize(member.browser(), authorizationRequest(app, "openid"))))
                .containsKey("code");
        owner.delete(path).expect(204);
        assertThat(owner.get("/api/v1/access-policies").expect(200).json()).isEmpty();
    }
}
