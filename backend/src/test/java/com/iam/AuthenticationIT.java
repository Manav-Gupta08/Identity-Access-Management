package com.iam;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.iam.support.Browser;
import com.iam.support.Browser.Response;
import com.iam.support.IntegrationTest;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class AuthenticationIT extends IntegrationTest {

    private static final String NEW_PASSWORD = "another-quite-long-passphrase";

    private Tenant tenant;
    private Person member;

    @BeforeEach
    void organization() {
        tenant = newTenant();
        member = newMember(tenant, "MEMBER");
    }

    private Response login(String email, String password) {
        return browser().post("/api/v1/auth/login", Map.of("email", email, "password", password));
    }

    @Test
    void wrongPasswordAndUnknownAccountLookTheSame() {
        Response wrong = login(member.email(), "not-the-password");
        Response unknown = login(randomEmail(), "not-the-password");

        assertThat(wrong.status()).isEqualTo(unknown.status()).isEqualTo(401);
        assertThat(wrong.text("detail")).isEqualTo(unknown.text("detail"));
        assertThat(wrong.code()).isEqualTo(unknown.code());
    }

    @Test
    void repeatedFailuresLockTheAccountWithoutSayingSo() {
        for (int i = 0; i < 5; i++) {
            login(member.email(), "wrong-" + i).expect(401);
        }

        assertThat(login(member.email(), PASSWORD).code())
                .as("the right password while locked")
                .isEqualTo("invalid_credentials");
        assertThat(mailbox.await(member.email(), "temporarily locked")).isNotNull();

        tenant.owner()
                .browser()
                .post("/api/v1/users/" + member.id() + "/unlock", null)
                .expect(200);
        login(member.email(), PASSWORD).expect(200);
    }

    @Test
    void oneSourceCannotKeepGuessing() {
        Browser guesser = browser();
        Response last;
        int guesses = 0;
        do {
            last = guesser.post("/api/v1/auth/login", Map.of("email", randomEmail(), "password", "guess"));
            guesses++;
        } while (last.status() == 401 && guesses < 60);

        assertThat(last.code()).isEqualTo("rate_limited");
        assertThat(last.header("Retry-After")).isNotNull();
        // Thirty a minute, and a few more if the next minute starts in between.
        assertThat(guesses).isGreaterThan(30);
    }

    @Test
    void resettingAPasswordWorksOnceAndEndsAllSessions() {
        browser()
                .post("/api/v1/auth/password/forgot", Map.of("email", member.email()))
                .expect(202);
        String token = mailbox.await(member.email(), "Reset").token();
        Map<String, String> reset = Map.of("token", token, "password", NEW_PASSWORD);

        browser().post("/api/v1/auth/password/reset", reset).expect(204);

        assertThat(member.browser().get("/api/v1/me").status()).isEqualTo(401);
        assertThat(login(member.email(), PASSWORD).status()).isEqualTo(401);
        login(member.email(), NEW_PASSWORD).expect(200);
        assertThat(browser().post("/api/v1/auth/password/reset", reset).code()).isEqualTo("invalid_token");
    }

    @Test
    void anAdministratorCanSendAResetLinkButNeverSetsThePassword() {
        tenant.owner()
                .browser()
                .post("/api/v1/users/" + member.id() + "/password-reset", null)
                .expect(202);

        browser()
                .post(
                        "/api/v1/auth/password/reset",
                        Map.of("token", mailbox.await(member.email(), "Reset").token(), "password", NEW_PASSWORD))
                .expect(204);
        login(member.email(), NEW_PASSWORD).expect(200);
    }

    @Test
    void askingToResetAnUnknownAddressRevealsNothing() {
        String stranger = randomEmail();

        browser()
                .post("/api/v1/auth/password/forgot", Map.of("email", stranger))
                .expect(202);

        await().during(Duration.ofMillis(300))
                .until(() -> mailbox.sentTo(stranger).isEmpty());
    }

    @Test
    void registeringATakenAddressTellsOnlyItsOwner() {
        browser()
                .post(
                        "/api/v1/auth/register",
                        Map.of(
                                "email",
                                member.email(),
                                "displayName",
                                "Somebody Else",
                                "password",
                                NEW_PASSWORD,
                                "organizationName",
                                "Other",
                                "organizationSlug",
                                unique("other")))
                .expect(202);

        assertThat(mailbox.await(member.email(), "already have an account")).isNotNull();
        login(member.email(), PASSWORD).expect(200);
    }

    @Test
    void weakPasswordsAreRefused() {
        for (String weak : List.of("short", "passwordpassword", member.email())) {
            assertThat(browser()
                            .post(
                                    "/api/v1/auth/register",
                                    Map.of(
                                            "email",
                                            member.email(),
                                            "displayName",
                                            "Weak",
                                            "password",
                                            weak,
                                            "organizationName",
                                            "Weak",
                                            "organizationSlug",
                                            unique("weak")))
                            .code())
                    .as(weak)
                    .isEqualTo("password_rejected");
        }
    }

    @Test
    void anUnverifiedAddressCannotSignIn() {
        String email = randomEmail();
        browser()
                .post(
                        "/api/v1/auth/register",
                        Map.of(
                                "email",
                                email,
                                "displayName",
                                "Early Bird",
                                "password",
                                PASSWORD,
                                "organizationName",
                                "Early",
                                "organizationSlug",
                                unique("early")))
                .expect(202);

        assertThat(login(email, PASSWORD).code()).isEqualTo("email_not_verified");
    }

    @Test
    void changingThePasswordKeepsThisDeviceAndSignsOutTheOthers() {
        Browser phone = browser();
        signIn(phone, member.email());

        assertThat(member.browser()
                        .post("/api/v1/me/password", Map.of("currentPassword", "wrong", "newPassword", NEW_PASSWORD))
                        .status())
                .isEqualTo(401);
        member.browser()
                .post("/api/v1/me/password", Map.of("currentPassword", PASSWORD, "newPassword", NEW_PASSWORD))
                .expect(204);

        assertThat(phone.get("/api/v1/me").status()).isEqualTo(401);
        assertThat(member.browser().get("/api/v1/me").status()).isEqualTo(200);
        assertThat(member.browser()
                        .post("/api/v1/me/password", Map.of("currentPassword", NEW_PASSWORD, "newPassword", PASSWORD))
                        .code())
                .as("returning to a recent password")
                .isEqualTo("password_rejected");
    }

    @Test
    void anAdministratorCanDemandANewPassword() {
        tenant.owner()
                .browser()
                .post("/api/v1/users/" + member.id() + "/require-password-change", null)
                .expect(204);
        Browser browser = browser();
        signIn(browser, member.email());

        assertThat(browser.get("/api/v1/me/sessions").code()).isEqualTo("action_required");
        browser.post("/api/v1/me/password", Map.of("currentPassword", PASSWORD, "newPassword", NEW_PASSWORD))
                .expect(204);
        browser.get("/api/v1/me/sessions").expect(200);
    }

    @Test
    void anInvitationAddsANewPersonWithItsRoles() {
        String email = randomEmail();
        tenant.owner()
                .browser()
                .post("/api/v1/invitations", Map.of("email", email, "roleIds", List.of(roleId(tenant, "VIEWER"))))
                .expect(201);
        String token = mailbox.await(email, "invited you").token();
        Browser browser = browser();

        assertThat(browser.post("/api/v1/auth/invitations/preview", Map.of("token", token))
                        .expect(200)
                        .text("email"))
                .isEqualTo(email);
        Map<String, String> acceptance = Map.of("token", token, "displayName", "Ivy Invited", "password", PASSWORD);
        browser.post("/api/v1/auth/invitations/accept", acceptance).expect(204);
        signIn(browser, email);

        assertThat(browser.get("/api/v1/auth/session")
                        .json()
                        .get("roles")
                        .get(0)
                        .asString())
                .isEqualTo("VIEWER");
        assertThat(browser().post("/api/v1/auth/invitations/accept", acceptance).code())
                .isEqualTo("invalid_token");
    }

    @Test
    void anExistingAccountJoinsOnlyWithItsOwnPassword() {
        Tenant second = newTenant();
        second.owner()
                .browser()
                .post(
                        "/api/v1/invitations",
                        Map.of("email", member.email(), "roleIds", List.of(roleId(second, "MEMBER"))))
                .expect(201);
        String token = mailbox.await(member.email(), "invited you").token();

        assertThat(browser()
                        .post("/api/v1/auth/invitations/accept", Map.of("token", token, "password", NEW_PASSWORD))
                        .status())
                .isEqualTo(401);
        browser()
                .post("/api/v1/auth/invitations/accept", Map.of("token", token, "password", PASSWORD))
                .expect(204);

        assertThat(member.browser().get("/api/v1/auth/session").json().get("organizations"))
                .hasSize(2);
    }

    @Test
    void selfRegistrationFollowsThePolicy() {
        Map<String, String> applicant = Map.of(
                "email",
                randomEmail(),
                "displayName",
                "Nora New",
                "password",
                PASSWORD,
                "organizationSlug",
                tenant.slug());
        assertThat(browser().post("/api/v1/auth/register/member", applicant).code())
                .isEqualTo("policy_violation");

        updatePolicy(tenant, Map.of("selfRegistrationEnabled", true, "allowedEmailDomains", List.of("example.test")));

        browser().post("/api/v1/auth/register/member", applicant).expect(202);
        assertThat(browser()
                        .post(
                                "/api/v1/auth/register/member",
                                Map.of(
                                        "email",
                                        "someone@elsewhere.test",
                                        "displayName",
                                        "Out Sider",
                                        "password",
                                        PASSWORD,
                                        "organizationSlug",
                                        tenant.slug()))
                        .code())
                .isEqualTo("policy_violation");
    }

    @Test
    void errorsCarryACorrelationIdAndNoInternals() {
        Response response =
                browser().header("X-Correlation-Id", "test-correlation").get("/api/v1/users/not-a-uuid");

        assertThat(response.header("X-Correlation-Id")).isEqualTo("test-correlation");
        assertThat(response.text("correlationId")).isEqualTo("test-correlation");
        assertThat(response.body()).doesNotContain("Exception", "com.iam");
    }
}
