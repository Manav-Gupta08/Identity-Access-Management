package com.iam;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.iam.support.Browser;
import com.iam.support.Browser.Response;
import com.iam.support.IntegrationTest;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class EmailChangeIT extends IntegrationTest {

    private static final String CONFIRM = "Confirm your new email address";

    private static Response request(Person person, String email) {
        return person.browser().post("/api/v1/me/email", Map.of("email", email));
    }

    private Response follow(String token) {
        return browser().post("/api/v1/auth/email/verify", Map.of("token", token));
    }

    private Response login(String email) {
        return browser().post("/api/v1/auth/login", Map.of("email", email, "password", PASSWORD));
    }

    private static String currentEmail(Person person) {
        return person.browser().get("/api/v1/me").expect(200).text("email");
    }

    @Test
    void takesEffectOnceTheNewAddressIsProved() {
        Tenant tenant = newTenant();
        Person owner = tenant.owner();
        String next = randomEmail();

        request(owner, next.toUpperCase()).expect(202);
        assertThat(currentEmail(owner)).as("before the link is followed").isEqualTo(owner.email());

        String token = mailbox.await(next, CONFIRM).token();
        follow(token).expect(204);

        assertThat(currentEmail(owner)).isEqualTo(next);
        login(next).expect(200);
        login(owner.email()).expect(401);
        mailbox.await(owner.email(), "Your email address was changed");
        assertThat(follow(token).code()).as("used up").isEqualTo("invalid_token");
        for (String type : List.of("EMAIL_CHANGE_REQUESTED", "EMAIL_CHANGED")) {
            assertThat(owner.browser()
                            .get("/api/v1/audit-events?type=" + type)
                            .expect(200)
                            .json()
                            .get("items"))
                    .as(type)
                    .hasSize(1);
        }
    }

    @Test
    void needsARecentProofOfIdentity() {
        Person owner = newTenant().owner();
        ageAuthentication(owner);

        assertThat(request(owner, randomEmail()).expect(403).code()).isEqualTo("step_up_required");
    }

    @Test
    void doesNotRevealWhoHasAnAccount() {
        Person owner = newTenant().owner();
        Person other = newTenant().owner();

        Response taken = request(owner, other.email()).expect(202);
        Response free = request(owner, randomEmail()).expect(202);

        assertThat(taken.body()).isEqualTo(free.body());
        mailbox.await(other.email(), "You already have an account");
        assertThat(mailbox.sentTo(other.email()))
                .noneMatch(mail -> mail.subject().equals(CONFIRM));
    }

    @Test
    void anAddressTakenInTheMeantimeIsRefused() {
        Person first = newTenant().owner();
        Person second = newTenant().owner();
        String wanted = randomEmail();
        request(first, wanted).expect(202);
        String firstToken = mailbox.await(wanted, CONFIRM).token();
        request(second, wanted).expect(202);
        String secondToken =
                await().until(() -> mailbox.await(wanted, CONFIRM).token(), token -> !token.equals(firstToken));

        follow(firstToken).expect(204);
        follow(secondToken).expect(409);
        assertThat(currentEmail(second)).isEqualTo(second.email());
    }

    @Test
    void respectsTheDomainsAnOrganizationAdmits() {
        Tenant tenant = newTenant();
        updatePolicy(tenant, Map.of("allowedEmailDomains", List.of("example.test")));

        assertThat(request(tenant.owner(), unique("person") + "@elsewhere.test")
                        .expect(422)
                        .code())
                .isEqualTo("policy_violation");
        request(tenant.owner(), randomEmail()).expect(202);
    }

    @Test
    void newPasswordCancelsAPendingChange() {
        Person owner = newTenant().owner();
        String next = randomEmail();
        request(owner, next).expect(202);
        String token = mailbox.await(next, CONFIRM).token();

        browser()
                .post("/api/v1/auth/password/forgot", Map.of("email", owner.email()))
                .expect(202);
        browser()
                .post(
                        "/api/v1/auth/password/reset",
                        Map.of(
                                "token",
                                mailbox.await(owner.email(), "Reset").token(),
                                "password",
                                "another-" + PASSWORD))
                .expect(204);

        assertThat(follow(token).expect(400).code()).isEqualTo("invalid_token");
    }

    @Test
    void refusesTheCurrentAddressAndMalformedOnes() {
        Browser browser = newTenant().owner().browser();
        String current = browser.get("/api/v1/me").text("email");

        for (String email : List.of(current, "not-an-address")) {
            assertThat(browser.post("/api/v1/me/email", Map.of("email", email))
                            .expect(400)
                            .json()
                            .at("/errors/0/field")
                            .asString())
                    .isEqualTo("email");
        }
    }
}
