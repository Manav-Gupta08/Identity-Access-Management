package com.iam;

import static org.assertj.core.api.Assertions.assertThat;

import com.iam.audit.AuditRetention;
import com.iam.membership.DormantMembers;
import com.iam.oauth.OAuthMaintenance;
import com.iam.support.OAuthIntegrationTest;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class MaintenanceIT extends OAuthIntegrationTest {

    @Autowired
    private DormantMembers dormant;

    @Autowired
    private AuditRetention retention;

    @Autowired
    private OAuthMaintenance oauth;

    private static void age(Tenant tenant, UUID userId, int days) {
        DATABASE.sql("""
                        UPDATE organization_memberships SET last_login_at = now() - make_interval(days => :days),
                            created_at = now() - make_interval(days => :days), updated_at = now() - make_interval(days => :days)
                        WHERE organization_id = :org AND user_id = :user
                        """)
                .param("days", days)
                .param("org", tenant.id())
                .param("user", userId)
                .update();
    }

    @Test
    void dormantMembersAreSuspendedButOwnersAndActiveMembersAreNot() {
        Tenant tenant = newTenant();
        Person sleeper = newMember(tenant, "MEMBER");
        Person regular = newMember(tenant, "MEMBER");
        updatePolicy(tenant, Map.of("inactiveUserSuspendDays", 30));
        age(tenant, sleeper.id(), 31);
        age(tenant, regular.id(), 29);
        age(tenant, tenant.owner().id(), 400);

        dormant.suspend();

        assertThat(sleeper.browser().get("/api/v1/me").status()).isEqualTo(401);
        assertThat(regular.browser().get("/api/v1/me").status()).isEqualTo(200);
        assertThat(tenant.owner()
                        .browser()
                        .get("/api/v1/audit-events?type=USER_AUTO_SUSPENDED")
                        .expect(200)
                        .json()
                        .get("items"))
                .hasSize(1);
    }

    @Test
    void retentionRemovesOnlyEventsPastTheirPeriod() {
        Tenant tenant = newTenant();
        updatePolicy(tenant, Map.of("auditRetentionDays", 90));
        for (int days : new int[] {89, 91}) {
            DATABASE.sql("""
                            INSERT INTO audit_events (id, organization_id, category, event_type, result, severity,
                                actor_type, target_label, occurred_at)
                            VALUES (gen_random_uuid(), :org, 'IDENTITY', 'USER_CREATED', 'SUCCESS', 'INFO', 'SYSTEM',
                                :label, now() - make_interval(days => :days))
                            """)
                    .param("org", tenant.id())
                    .param("label", "aged-" + days)
                    .param("days", days)
                    .update();
        }

        retention.apply();

        assertThat(DATABASE.sql(
                                "SELECT target_label FROM audit_events WHERE organization_id = :org AND target_label LIKE 'aged-%'")
                        .param("org", tenant.id())
                        .query(String.class)
                        .list())
                .containsExactly("aged-89");
    }

    @Test
    void rotatingSigningKeysKeepsIssuedTokensValid() {
        Tenant tenant = newTenant();
        App app = newWebApp(tenant);
        String token = redeem(app, code(tenant.owner().browser(), app, "openid"))
                .expect(200)
                .text("access_token");
        DATABASE.sql("UPDATE signing_keys SET created_at = created_at - interval '60 days'")
                .update();

        assertThat(oauth.rotateKeys()).isEqualTo(1);
        assertThat(oauth.rotateKeys()).as("a second run").isZero();

        assertThat(browser().get("/oauth2/jwks").expect(200).json().get("keys")).hasSize(2);
        assertThat(bearer(token).get("/userinfo").status()).isEqualTo(200);
        redeem(app, code(tenant.owner().browser(), app, "openid")).expect(200);
    }
}
