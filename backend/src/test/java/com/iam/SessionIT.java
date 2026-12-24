package com.iam;

import static org.assertj.core.api.Assertions.assertThat;

import com.iam.support.Browser;
import com.iam.support.IntegrationTest;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class SessionIT extends IntegrationTest {

    private Tenant tenant;
    private Person member;

    @BeforeEach
    void organization() {
        tenant = newTenant();
        member = newMember(tenant, "MEMBER");
    }

    private static UUID sessionOf(Person person) {
        return DATABASE.sql("SELECT id FROM user_sessions WHERE user_id = :id AND revoked_at IS NULL")
                .param("id", person.id())
                .query(UUID.class)
                .single();
    }

    private static void shift(Person person, String column, String interval) {
        DATABASE.sql("UPDATE user_sessions SET " + column
                        + " = now() - cast(:interval AS interval) WHERE user_id = :id")
                .param("interval", interval)
                .param("id", person.id())
                .update();
    }

    @Test
    void theCookieIsHardenedAndTheTokenIsStoredOnlyAsAHash() {
        String cookie = signIn(browser(), member.email()).raw().headers().allValues("Set-Cookie").stream()
                .filter(value -> value.startsWith("__Host-iam_session="))
                .findFirst()
                .orElseThrow();

        assertThat(cookie)
                .contains("Secure", "HttpOnly", "SameSite=Lax", "Path=/")
                .doesNotContain("Domain");
        String token = member.browser().cookies().get("__Host-iam_session");
        assertThat(DATABASE.sql("SELECT count(*) FROM user_sessions s WHERE s::text LIKE '%' || :token || '%'")
                        .param("token", token)
                        .query(Long.class)
                        .single())
                .isZero();
    }

    @Test
    void someoneElsesSessionCannotBeRevoked() {
        Person other = newMember(tenant, "MEMBER");
        UUID target = sessionOf(other);

        assertThat(member.browser().delete("/api/v1/me/sessions/" + target).status())
                .isEqualTo(404);
        assertThat(member.browser().delete("/api/v1/sessions/" + target).status())
                .isEqualTo(403);
        assertThat(newTenant()
                        .owner()
                        .browser()
                        .delete("/api/v1/sessions/" + target)
                        .status())
                .as("an administrator of another organization")
                .isEqualTo(404);
        assertThat(other.browser().get("/api/v1/me").status()).isEqualTo(200);
    }

    @Test
    void anAdministratorCanEndASessionAtOnce() {
        tenant.owner().browser().delete("/api/v1/sessions/" + sessionOf(member)).expect(204);

        assertThat(member.browser().get("/api/v1/me").code()).isEqualTo("unauthenticated");
    }

    @Test
    void aPersonCanSignOutTheirOtherDevices() {
        Browser phone = browser();
        signIn(phone, member.email());
        assertThat(member.browser().get("/api/v1/me/sessions").expect(200).json())
                .hasSize(2);

        assertThat(member.browser()
                        .delete("/api/v1/me/sessions")
                        .expect(200)
                        .json()
                        .get("revoked")
                        .asInt())
                .isEqualTo(1);

        assertThat(phone.get("/api/v1/me").status()).isEqualTo(401);
        assertThat(member.browser().get("/api/v1/me").status()).isEqualTo(200);
    }

    @Test
    void signingOutInvalidatesTheTokenItself() {
        String token = member.browser().cookies().get("__Host-iam_session");
        member.browser().post("/api/v1/auth/logout", null).expect(204);
        assertThat(member.browser().cookies()).doesNotContainKey("__Host-iam_session");

        Browser thief = browser();
        thief.cookies().put("__Host-iam_session", token);
        assertThat(thief.get("/api/v1/me").status()).isEqualTo(401);
    }

    @Test
    void sessionsEndAtTheirMaximumAgeAndWhenIdle() {
        shift(member, "expires_at", "1 second");
        assertThat(member.browser().get("/api/v1/me").status()).isEqualTo(401);

        signIn(member.browser(), member.email());
        shift(member, "last_active_at", "2 hours");
        assertThat(member.browser().get("/api/v1/me").status()).isEqualTo(401);
    }

    @Test
    void suspendedMembersLoseAccessImmediatelyAndCannotSignIn() {
        tenant.owner()
                .browser()
                .post("/api/v1/users/" + member.id() + "/suspend", null)
                .expect(200);

        assertThat(member.browser().get("/api/v1/me").status()).isEqualTo(401);
        assertThat(browser()
                        .post("/api/v1/auth/login", Map.of("email", member.email(), "password", PASSWORD))
                        .status())
                .isBetween(401, 403);
    }

    @Test
    void disabledAccountsCannotSignIn() {
        DATABASE.sql("UPDATE users SET status = 'DISABLED' WHERE id = :id")
                .param("id", member.id())
                .update();

        assertThat(member.browser().get("/api/v1/me").status()).isEqualTo(401);
        assertThat(browser()
                        .post("/api/v1/auth/login", Map.of("email", member.email(), "password", PASSWORD))
                        .code())
                .isEqualTo("invalid_credentials");
    }

    @Test
    void changesWithoutACsrfTokenAreRejected() {
        Browser browser = member.browser();
        browser.cookies().remove("XSRF-TOKEN");

        assertThat(browser.send("POST", "/api/v1/auth/logout", null, null).code())
                .isEqualTo("csrf_rejected");
        assertThat(browser.get("/api/v1/me").status()).isEqualTo(200);
    }

    @Test
    void switchingOrganizationReplacesTheSession() {
        Browser browser = tenant.owner().browser();
        String slug = unique("second");
        browser.post("/api/v1/auth/organizations", Map.of("name", "Second", "slug", slug))
                .expect(201);
        String before = browser.cookies().get("__Host-iam_session");

        browser.post("/api/v1/auth/switch-organization", Map.of("organization", slug))
                .expect(200);

        assertThat(browser.get("/api/v1/organization").expect(200).text("slug")).isEqualTo(slug);
        assertThat(browser.cookies().get("__Host-iam_session")).isNotEqualTo(before);
        assertThat(browser.get("/api/v1/users").json().get("total").asLong()).isEqualTo(1);
    }
}
