package com.iam;

import static org.assertj.core.api.Assertions.assertThat;

import com.iam.support.IntegrationTest;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class PrivilegeEscalationIT extends IntegrationTest {

    private Tenant tenant;

    @BeforeEach
    void organization() {
        tenant = newTenant();
    }

    private static Map<String, List<UUID>> roles(UUID... ids) {
        return Map.of("roleIds", List.of(ids));
    }

    @Test
    void aMemberCannotGrantThemselvesAnything() {
        Person member = newMember(tenant, "MEMBER");

        assertThat(member.browser()
                        .put("/api/v1/users/" + member.id() + "/roles", roles(roleId(tenant, "ADMIN")))
                        .code())
                .isEqualTo("access_denied");
        assertThat(member.browser()
                        .post(
                                "/api/v1/roles",
                                Map.of("key", "MINE", "name", "Mine", "permissions", List.of("users.read")))
                        .code())
                .isEqualTo("access_denied");
        assertThat(member.browser().get("/api/v1/auth/session").json().get("permissions"))
                .isEmpty();
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "users",
                "invitations",
                "roles",
                "permissions",
                "organization",
                "security-policy",
                "sessions",
                "applications",
                "access-policies",
                "audit-events",
                "authentication-events",
                "dashboard",
                "dashboard/security"
            })
    void aPlainMemberSeesNoAdministrativeData(String resource) {
        Person member = newMember(tenant, "MEMBER");

        assertThat(member.browser().get("/api/v1/" + resource).code()).isEqualTo("access_denied");
    }

    @Test
    void anAdministratorCannotReachOwnership() {
        Person admin = newMember(tenant, "ADMIN");
        Person member = newMember(tenant, "MEMBER");
        UUID owner = roleId(tenant, "OWNER");

        assertThat(admin.browser()
                        .put("/api/v1/users/" + admin.id() + "/roles", roles(owner))
                        .status())
                .as("changing their own roles")
                .isEqualTo(403);
        assertThat(admin.browser()
                        .put("/api/v1/users/" + member.id() + "/roles", roles(owner))
                        .status())
                .as("making someone else an owner")
                .isEqualTo(403);
        assertThat(admin.browser()
                        .post("/api/v1/users/" + tenant.owner().id() + "/suspend", null)
                        .status())
                .as("suspending an owner")
                .isEqualTo(403);
        assertThat(admin.browser()
                        .post("/api/v1/invitations", Map.of("email", randomEmail(), "roleIds", List.of(owner)))
                        .status())
                .as("inviting an owner")
                .isEqualTo(403);
    }

    @Test
    void rolesCannotCarryPermissionsTheirAuthorLacks() {
        tenant.owner()
                .browser()
                .post(
                        "/api/v1/roles",
                        Map.of(
                                "key", "ROLE_EDITOR",
                                "name", "Role editor",
                                "permissions", List.of("roles.read", "roles.manage", "roles.assign", "users.read")))
                .expect(201);
        Person editor = newMember(tenant, "ROLE_EDITOR");
        Person member = newMember(tenant, "MEMBER");

        assertThat(editor.browser()
                        .post(
                                "/api/v1/roles",
                                Map.of("key", "SNEAKY", "name", "Sneaky", "permissions", List.of("policies.manage")))
                        .status())
                .isEqualTo(403);
        assertThat(editor.browser()
                        .post(
                                "/api/v1/roles",
                                Map.of(
                                        "key",
                                        "SNEAKY",
                                        "name",
                                        "Sneaky",
                                        "parentRoleId",
                                        roleId(tenant, "ADMIN"),
                                        "permissions",
                                        List.of()))
                        .status())
                .as("inheriting them instead")
                .isEqualTo(403);
        assertThat(editor.browser()
                        .put("/api/v1/users/" + member.id() + "/roles", roles(roleId(tenant, "ADMIN")))
                        .status())
                .isEqualTo(403);
    }

    @Test
    void theLastOwnerCannotBeRemoved() {
        Person second = newMember(tenant, "OWNER");
        String first = "/api/v1/users/" + tenant.owner().id();

        second.browser().post(first + "/suspend", null).expect(200);

        assertThat(second.browser()
                        .put("/api/v1/users/" + second.id() + "/roles", roles(roleId(tenant, "MEMBER")))
                        .status())
                .isIn(403, 409);
        assertThat(second.browser().delete("/api/v1/users/" + second.id()).status())
                .isIn(403, 409);
    }

    @Test
    void builtInRolesAreFixedAndTheirNamesReserved() {
        String admin = "/api/v1/roles/" + roleId(tenant, "ADMIN");

        assertThat(tenant.owner().browser().delete(admin).status()).isBetween(400, 409);
        assertThat(tenant.owner()
                        .browser()
                        .post("/api/v1/roles", Map.of("key", "OWNER", "name", "Owner", "permissions", List.of()))
                        .status())
                .isBetween(400, 409);
    }

    @Test
    void takingARoleAwayWorksOnTheNextRequest() {
        Person viewer = newMember(tenant, "VIEWER");
        viewer.browser().get("/api/v1/users").expect(200);

        tenant.owner()
                .browser()
                .put("/api/v1/users/" + viewer.id() + "/roles", roles(roleId(tenant, "MEMBER")))
                .expect(200);

        assertThat(viewer.browser().get("/api/v1/users").code()).isEqualTo("access_denied");
    }

    @Test
    void changingWhatARoleGrantsWorksOnTheNextRequest() {
        String role = tenant.owner()
                .browser()
                .post("/api/v1/roles", Map.of("key", "READER", "name", "Reader", "permissions", List.of("users.read")))
                .expect(201)
                .text("id");
        Person reader = newMember(tenant, "READER");
        reader.browser().get("/api/v1/users").expect(200);

        tenant.owner()
                .browser()
                .put("/api/v1/roles/" + role, Map.of("name", "Reader", "permissions", List.of(), "version", 0))
                .expect(200);

        assertThat(reader.browser().get("/api/v1/users").code()).isEqualTo("access_denied");
    }

    @Test
    void refusalsAreAudited() {
        Person member = newMember(tenant, "MEMBER");
        member.browser().get("/api/v1/users").expect(403);

        assertThat(tenant.owner()
                        .browser()
                        .get("/api/v1/audit-events?type=ACCESS_DENIED")
                        .expect(200)
                        .json()
                        .at("/items/0/actor")
                        .asString())
                .isEqualTo(member.email());
    }
}
