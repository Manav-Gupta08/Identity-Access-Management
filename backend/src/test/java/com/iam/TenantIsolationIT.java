package com.iam;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.iam.support.Browser;
import com.iam.support.OAuthIntegrationTest;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

/** Administrators have full rights in their own organization and none anywhere else. */
class TenantIsolationIT extends OAuthIntegrationTest {

    private Tenant victim;
    private Browser attacker;

    @BeforeEach
    void twoOrganizations() {
        victim = newTenant();
        attacker = newTenant().owner().browser();
    }

    @Test
    void usersOfAnotherOrganizationCannotBeReadOrChanged() {
        Person target = newMember(victim, "MEMBER");
        String path = "/api/v1/users/" + target.id();

        assertThat(attacker.get(path).status()).isEqualTo(404);
        assertThat(attacker.put(path, Map.of("jobTitle", "Changed")).status()).isEqualTo(404);
        assertThat(attacker.post(path + "/suspend", null).status()).isEqualTo(404);
        assertThat(attacker.delete(path).status()).isEqualTo(404);
        assertThat(attacker.delete(path + "/mfa").status()).isEqualTo(404);
        assertThat(attacker.post(path + "/password-reset", null).status()).isEqualTo(404);
        assertThat(attacker.get(path + "/sessions").expect(200).json()).isEmpty();
        assertThat(attacker.get("/api/v1/users?search=" + target.email())
                        .expect(200)
                        .json()
                        .get("total")
                        .asLong())
                .isZero();
        assertThat(target.browser().get("/api/v1/me").status()).isEqualTo(200);
    }

    @Test
    void rolesOfAnotherOrganizationCannotBeReadChangedOrAssigned() {
        String roleId = victim.owner()
                .browser()
                .post(
                        "/api/v1/roles",
                        Map.of("key", "SUPPORT", "name", "Support", "permissions", List.of("users.read")))
                .expect(201)
                .text("id");
        String path = "/api/v1/roles/" + roleId;

        assertThat(attacker.get(path).status()).isEqualTo(404);
        assertThat(attacker.put(path, Map.of("name", "Taken over", "permissions", List.of(), "version", 0))
                        .status())
                .isEqualTo(404);
        assertThat(attacker.delete(path).status()).isEqualTo(404);
        assertThat(attacker.get("/api/v1/roles").body()).doesNotContain(roleId);

        Tenant other = newTenant();
        Person member = newMember(other, "MEMBER");
        assertThat(other.owner()
                        .browser()
                        .put("/api/v1/users/" + member.id() + "/roles", Map.of("roleIds", List.of(roleId)))
                        .status())
                .isEqualTo(404);
    }

    @Test
    void applicationsOfAnotherOrganizationCannotBeReadOrChanged() {
        App app = newWebApp(victim);
        String path = "/api/v1/applications/" + app.id();
        String clientPath = path + "/clients/" + app.clientUuid();

        assertThat(attacker.get(path).status()).isEqualTo(404);
        assertThat(attacker.get(path + "/clients").status()).isEqualTo(404);
        assertThat(attacker.post(path + "/disable", null).status()).isEqualTo(404);
        assertThat(attacker.post(clientPath + "/secret", null).status()).isEqualTo(404);
        assertThat(attacker.delete(clientPath).status()).isEqualTo(404);
        assertThat(attacker.delete(path).status()).isEqualTo(404);
        assertThat(redeem(app, code(victim.owner().browser(), app, "openid")).status())
                .isEqualTo(200);
    }

    @Test
    void auditEventsAndPoliciesStayInTheirOrganization() {
        String policyId = victim.owner()
                .browser()
                .post(
                        "/api/v1/access-policies",
                        Map.of(
                                "name",
                                "Block",
                                "effect",
                                "DENY",
                                "actions",
                                List.of("application.access"),
                                "conditions",
                                Map.of("attribute", "user.department", "operator", "EQUALS", "value", "Temp"),
                                "enabled",
                                true))
                .expect(201)
                .text("id");

        assertThat(attacker.get("/api/v1/access-policies/" + policyId).status()).isEqualTo(404);
        assertThat(attacker.delete("/api/v1/access-policies/" + policyId).status())
                .isEqualTo(404);
        assertThat(attacker.get("/api/v1/audit-events").expect(200).body())
                .doesNotContain(victim.owner().email());
        assertThat(attacker.get("/api/v1/authentication-events?userId="
                                + victim.owner().id())
                        .expect(200)
                        .json()
                        .get("items"))
                .isEmpty();
    }

    @Test
    void theOrganizationComesFromTheSessionAndNotFromTheRequest() {
        assertThat(attacker.header("X-Organization-Id", victim.id().toString())
                        .get("/api/v1/organization?organizationId=" + victim.id())
                        .expect(200)
                        .text("id"))
                .isNotEqualTo(victim.id().toString());
        assertThat(attacker.post("/api/v1/auth/switch-organization", Map.of("organization", victim.slug()))
                        .status())
                .isEqualTo(403);
    }

    /** The database refuses too, so a query that forgets its organization filter still leaks nothing. */
    @Test
    void theDatabaseHidesOtherOrganizationsFromTheRuntimeRole() {
        DriverManagerDataSource dataSource = runtimeDataSource();
        JdbcClient runtime = JdbcClient.create(dataSource);
        TransactionTemplate transaction = new TransactionTemplate(new DataSourceTransactionManager(dataSource));

        assertThat(runtime.sql("SELECT count(*) FROM organization_memberships")
                        .query(Long.class)
                        .single())
                .as("rows visible without any scope")
                .isZero();
        transaction.executeWithoutResult(status -> {
            runtime.sql("SELECT set_config('app.organization_id', :id, true)")
                    .param("id", victim.id().toString())
                    .query(String.class)
                    .single();
            for (String table : List.of("organization_memberships", "audit_events", "user_sessions", "applications")) {
                List<UUID> visible = runtime.sql("SELECT DISTINCT organization_id FROM " + table)
                        .query(UUID.class)
                        .list();
                assertThat(visible).as(table).isSubsetOf(victim.id());
            }
            assertThat(runtime.sql("SELECT count(*) FROM mfa_methods")
                            .query(Long.class)
                            .single())
                    .isZero();
        });
    }

    @Test
    void theRuntimeRoleCannotRewriteHistoryOrTheSchema() {
        JdbcClient runtime = JdbcClient.create(runtimeDataSource());

        for (String statement : List.of(
                "UPDATE audit_events SET result = 'SUCCESS'",
                "DELETE FROM audit_events",
                "TRUNCATE authentication_events",
                "ALTER TABLE users DISABLE ROW LEVEL SECURITY",
                "DROP TRIGGER audit_events_append_only ON audit_events")) {
            assertThatThrownBy(() -> runtime.sql(statement).update())
                    .as(statement)
                    .isInstanceOf(DataAccessException.class);
        }
        // Not even a superuser changes an event by accident.
        assertThatThrownBy(
                        () -> DATABASE.sql("UPDATE audit_events SET actor_label = 'nobody' WHERE organization_id = :id")
                                .param("id", victim.id())
                                .update())
                .hasMessageContaining("append-only");
    }
}
