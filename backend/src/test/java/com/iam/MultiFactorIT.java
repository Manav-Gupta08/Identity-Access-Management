package com.iam;

import static org.assertj.core.api.Assertions.assertThat;

import com.eatthepath.otp.TimeBasedOneTimePasswordGenerator;
import com.iam.support.Browser;
import com.iam.support.Browser.Response;
import com.iam.support.OAuthIntegrationTest;
import com.iam.support.SoftwarePasskey;
import java.net.URI;
import java.security.InvalidKeyException;
import java.time.Instant;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import javax.crypto.spec.SecretKeySpec;
import org.bouncycastle.util.encoders.Base32;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

class MultiFactorIT extends OAuthIntegrationTest {

    private static final int STEP_SECONDS = 30;

    private Tenant tenant;
    private Person member;
    private Browser browser;

    @BeforeEach
    void organization() {
        tenant = newTenant();
        member = newMember(tenant, "MEMBER");
        browser = member.browser();
    }

    /** @param steps 0 for the current code, 1 for the next one, which the server accepts to allow for clock drift */
    private static String code(String secret, int steps) {
        byte[] key = Base32.decode(secret + "=".repeat((8 - secret.length() % 8) % 8));
        try {
            return new TimeBasedOneTimePasswordGenerator()
                    .generateOneTimePasswordString(
                            new SecretKeySpec(key, "HmacSHA1"), Instant.now().plusSeconds((long) steps * STEP_SECONDS));
        } catch (InvalidKeyException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private record Authenticator(String secret, List<String> recoveryCodes) {}

    private static Authenticator enroll(Browser browser) {
        Browser.Response enrollment = browser.post("/api/v1/me/mfa/totp", null).expect(200);
        String secret = enrollment.text("secret");
        assertThat(URI.create(enrollment.text("uri")).getQuery())
                .contains("secret=" + secret, "issuer=Identity and Access Management&");
        JsonNode codes = browser.post("/api/v1/me/mfa/totp/confirm", Map.of("code", code(secret, 0)))
                .expect(200)
                .json()
                .get("recoveryCodes");
        return new Authenticator(
                secret, codes.valueStream().map(JsonNode::asString).toList());
    }

    private Browser challenged() {
        Browser fresh = browser();
        assertThat(signIn(fresh, member.email()).text("status")).isEqualTo("CHALLENGE_REQUIRED");
        return fresh;
    }

    private static Response answer(Browser browser, String method, String value) {
        return browser.post("/api/v1/auth/login/code", Map.of("method", method, "value", value));
    }

    @Test
    void signingInNeedsTheSecondFactorOnceEnrolled() {
        Authenticator authenticator = enroll(browser);
        Browser fresh = challenged();

        assertThat(fresh.get("/api/v1/me").status())
                .as("after the password alone")
                .isEqualTo(401);
        assertThat(answer(fresh, "TOTP", "000000").code()).isEqualTo("invalid_code");
        String next = code(authenticator.secret(), 1);
        answer(fresh, "TOTP", next).expect(200);

        assertThat(fresh.get("/api/v1/auth/session")
                        .json()
                        .get("assuranceLevel")
                        .asInt())
                .isEqualTo(2);
        assertThat(answer(challenged(), "TOTP", next).code())
                .as("the same code again")
                .isEqualTo("invalid_code");
    }

    @Test
    void anAttemptAllowsOnlyAFewGuesses() {
        Authenticator authenticator = enroll(browser);
        Browser fresh = challenged();
        for (int i = 0; i < 5; i++) {
            answer(fresh, "TOTP", "00000" + i).expect(401);
        }

        assertThat(answer(fresh, "TOTP", code(authenticator.secret(), 1)).code())
                .isIn("login_expired", "invalid_code");
    }

    @Test
    void aRecoveryCodeWorksExactlyOnce() {
        Authenticator authenticator = enroll(browser);
        String recovery = authenticator.recoveryCodes().getFirst();

        answer(challenged(), "RECOVERY_CODE", recovery).expect(200);

        assertThat(answer(challenged(), "RECOVERY_CODE", recovery).code()).isEqualTo("invalid_code");
        assertThat(browser.get("/api/v1/me/mfa")
                        .expect(200)
                        .json()
                        .get("recoveryCodesRemaining")
                        .asInt())
                .isEqualTo(authenticator.recoveryCodes().size() - 1);
    }

    @Test
    void secretsAreEncryptedAndCodesHashed() {
        Authenticator authenticator = enroll(browser);
        String stored =
                DATABASE.sql("""
                        SELECT (SELECT string_agg(m::text, ' ') FROM mfa_methods m WHERE user_id = :id)
                            || (SELECT string_agg(r::text, ' ') FROM recovery_codes r WHERE user_id = :id)
                        """).param("id", member.id()).query(String.class).single();

        byte[] key = Base32.decode(
                authenticator.secret() + "=".repeat((8 - authenticator.secret().length() % 8) % 8));
        assertThat(stored)
                .doesNotContain(HexFormat.of().formatHex(key))
                .doesNotContain(authenticator.secret())
                .doesNotContain(authenticator.recoveryCodes());
    }

    /** Hiding a button is not protection: the API itself has to refuse. */
    @Test
    void sensitiveOperationsNeedARecentProofEvenWhenCalledDirectly() {
        Browser owner = tenant.owner().browser();
        Map<String, Object> role = Map.of("key", "AUDITOR", "name", "Auditor", "permissions", List.of("audit.read"));
        ageAuthentication(tenant.owner());

        assertThat(owner.post("/api/v1/roles", role).code()).isEqualTo("step_up_required");
        assertThat(owner.put(
                                "/api/v1/security-policy",
                                owner.get("/api/v1/security-policy").json())
                        .code())
                .isEqualTo("step_up_required");
        assertThat(owner.delete("/api/v1/users/" + member.id()).code()).isEqualTo("step_up_required");
        assertThat(owner.get("/api/v1/audit-events/export").code()).isEqualTo("step_up_required");
        assertThat(owner.post("/api/v1/me/mfa/totp", null).code()).isEqualTo("step_up_required");
        assertThat(owner.get("/api/v1/users").status()).as("reading").isEqualTo(200);

        String before = owner.cookies().get("__Host-iam_session");
        assertThat(owner.post("/api/v1/auth/step-up", Map.of("method", "PASSWORD", "value", "wrong"))
                        .status())
                .isEqualTo(401);
        owner.post("/api/v1/auth/step-up", Map.of("method", "PASSWORD", "value", PASSWORD))
                .expect(204);
        assertThat(owner.cookies().get("__Host-iam_session")).isNotEqualTo(before);
        owner.post("/api/v1/roles", role).expect(201);
    }

    @Test
    void aPasswordDoesNotSatisfyStepUpOnceAFactorExists() {
        Authenticator authenticator = enroll(browser);
        ageAuthentication(member);

        assertThat(browser.get("/api/v1/auth/step-up").json().get("methods").toString())
                .contains("TOTP")
                .doesNotContain("PASSWORD");
        assertThat(browser.post("/api/v1/auth/step-up", Map.of("method", "PASSWORD", "value", PASSWORD))
                        .status())
                .isBetween(400, 403);
        browser.post("/api/v1/auth/step-up", Map.of("method", "TOTP", "value", code(authenticator.secret(), 1)))
                .expect(204);
    }

    @Test
    void anEnforcedPolicyMakesMembersEnrollBeforeAnythingElse() {
        updatePolicy(tenant, Map.of("mfaRequirement", "EVERYONE"));
        Browser fresh = browser();
        signIn(fresh, member.email());

        assertThat(fresh.get("/api/v1/auth/session")
                        .json()
                        .get("requiredActions")
                        .toString())
                .isEqualTo("[\"ENROLL_MFA\"]");
        assertThat(fresh.get("/api/v1/me/sessions").code()).isEqualTo("action_required");
        enroll(fresh);
        fresh.get("/api/v1/me/sessions").expect(200);
    }

    @Test
    void anAdministratorCanResetAFactorButNotForSharedAccounts() {
        enroll(browser);
        Browser owner = tenant.owner().browser();
        owner.delete("/api/v1/users/" + member.id() + "/mfa").expect(204);
        assertThat(signIn(browser(), member.email()).text("status")).isEqualTo("AUTHENTICATED");

        signIn(browser, member.email());
        enroll(browser);
        Tenant second = newTenant();
        second.owner()
                .browser()
                .post(
                        "/api/v1/invitations",
                        Map.of("email", member.email(), "roleIds", List.of(roleId(second, "MEMBER"))))
                .expect(201);
        browser()
                .post(
                        "/api/v1/auth/invitations/accept",
                        Map.of(
                                "token",
                                mailbox.await(member.email(), "invited you").token(),
                                "password",
                                PASSWORD))
                .expect(204);

        assertThat(second.owner()
                        .browser()
                        .delete("/api/v1/users/" + member.id() + "/mfa")
                        .code())
                .as("an account that also belongs to another organization")
                .isEqualTo("policy_violation");
    }

    private SoftwarePasskey registerPasskey() {
        SoftwarePasskey passkey = new SoftwarePasskey(ISSUER);
        JsonNode options = browser.post("/api/v1/me/mfa/passkeys/options", null)
                .expect(200)
                .json();
        browser.post("/api/v1/me/mfa/passkeys", Map.of("label", "Laptop", "credential", passkey.register(options)))
                .expect(201);
        return passkey;
    }

    private static Response passwordless(Browser fresh, SoftwarePasskey passkey) {
        JsonNode options = fresh.post("/api/v1/auth/login/passkey/options", null)
                .expect(200)
                .json();
        return fresh.post("/api/v1/auth/login/passkey", Map.of("credential", passkey.sign(options)));
    }

    @Test
    void aPasskeySignsInWithoutAPassword() {
        SoftwarePasskey passkey = registerPasskey();
        Browser fresh = browser();

        passwordless(fresh, passkey).expect(200);

        JsonNode session = fresh.get("/api/v1/auth/session").json();
        assertThat(session.at("/user/id").asString()).isEqualTo(member.id().toString());
        assertThat(session.get("assuranceLevel").asInt()).isEqualTo(2);
    }

    @Test
    void aPasskeyAnswerCannotBeReplayed() {
        SoftwarePasskey passkey = registerPasskey();
        Browser fresh = browser();
        JsonNode options = fresh.post("/api/v1/auth/login/passkey/options", null)
                .expect(200)
                .json();
        Map<String, Object> answer = Map.of("credential", passkey.sign(options));
        fresh.post("/api/v1/auth/login/passkey", answer).expect(200);

        Browser thief = browser();
        thief.post("/api/v1/auth/login/passkey/options", null).expect(200);
        assertThat(thief.post("/api/v1/auth/login/passkey", answer).status()).isEqualTo(401);
    }

    @Test
    void passkeysFromTheWrongSiteOrWithoutUserVerificationAreRefused() {
        JsonNode options = browser.post("/api/v1/me/mfa/passkeys/options", null)
                .expect(200)
                .json();
        assertThat(browser.post(
                                "/api/v1/me/mfa/passkeys",
                                Map.of(
                                        "label",
                                        "Phished",
                                        "credential",
                                        new SoftwarePasskey("https://phish.example.test").register(options)))
                        .code())
                .isEqualTo("invalid_code");

        SoftwarePasskey touchOnly = registerPasskey().withoutUserVerification();
        assertThat(passwordless(browser(), touchOnly).status()).isEqualTo(401);
    }

    @Test
    void aPasskeyAlsoServesAsSecondFactorAndForStepUp() {
        SoftwarePasskey passkey = registerPasskey();
        Browser fresh = challenged();
        JsonNode options = fresh.post("/api/v1/auth/login/passkey-challenge/options", null)
                .expect(200)
                .json();
        fresh.post("/api/v1/auth/login/passkey-challenge", Map.of("credential", passkey.sign(options)))
                .expect(200);

        ageAuthentication(member);
        assertThat(fresh.post("/api/v1/me/mfa/recovery-codes", null).code()).isEqualTo("step_up_required");
        JsonNode stepUp = fresh.post("/api/v1/auth/step-up/passkey/options", null)
                .expect(200)
                .json();
        fresh.post("/api/v1/auth/step-up/passkey", Map.of("credential", passkey.sign(stepUp)))
                .expect(204);
        fresh.post("/api/v1/me/mfa/recovery-codes", null).expect(200);
    }

    @Test
    void anApplicationCanDemandAStrongerSignIn() {
        Map<String, Object> settings = new HashMap<>(applicationSettings(unique("Payroll")));
        settings.put("requiredAssuranceLevel", 2);
        App payroll = newApp(tenant, "WEB", settings, clientSettings(List.of("openid")));

        assertThat(authorize(browser, authorizationRequest(payroll, "openid")).header("Location"))
                .startsWith("/step-up?continue=");
        Map<String, String> silent = authorizationRequest(payroll, "openid");
        silent.put("prompt", "none");
        assertThat(redirectParameters(authorize(browser, silent))).containsEntry("error", "interaction_required");

        enroll(browser);
        JsonNode id = claims(
                redeem(payroll, code(browser, payroll, "openid")).expect(200).text("id_token"));
        assertThat(id.get("acr").asString()).isEqualTo("urn:iam:aal:2");
        assertThat(id.get("amr").toString()).contains("mfa", "otp");
    }
}
