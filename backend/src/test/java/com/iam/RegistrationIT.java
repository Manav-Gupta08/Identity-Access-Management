package com.iam;

import static org.assertj.core.api.Assertions.assertThat;

import com.iam.support.Browser;
import com.iam.support.Browser.Response;
import com.iam.support.IntegrationTest;
import org.junit.jupiter.api.Test;

class RegistrationIT extends IntegrationTest {

    @Test
    void registeringCreatesAnOrganizationOwnedByTheApplicant() {
        Tenant tenant = newTenant();

        Response session = tenant.owner().browser().get("/api/v1/auth/session").expect(200);

        assertThat(session.json().at("/authenticated").asBoolean()).isTrue();
        assertThat(session.json().at("/organization/slug").asString()).isEqualTo(tenant.slug());
        assertThat(session.json().get("roles")).extracting(Object::toString).containsExactly("\"OWNER\"");
    }

    @Test
    void anAnonymousVisitorHasNoSession() {
        Browser visitor = browser();

        assertThat(visitor.get("/api/v1/auth/session")
                        .expect(200)
                        .json()
                        .get("authenticated")
                        .asBoolean())
                .isFalse();
        assertThat(visitor.get("/api/v1/users").expect(401).code()).isEqualTo("unauthenticated");
    }
}
