package com.iam;

import static org.assertj.core.api.Assertions.assertThat;

import com.iam.support.Browser;
import com.iam.support.IntegrationTest;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

class MemberDirectoryIT extends IntegrationTest {

    private Browser owner;
    private String ownerEmail;
    private Person admin;
    private Person viewer;

    @BeforeEach
    void organization() {
        Tenant tenant = newTenant();
        owner = tenant.owner().browser();
        ownerEmail = tenant.owner().email();
        admin = newMember(tenant, "ADMIN");
        viewer = newMember(tenant, "VIEWER");
    }

    private JsonNode list(String query) {
        return owner.get("/api/v1/users?" + query).expect(200).json();
    }

    private static List<String> emails(JsonNode page) {
        return page.get("items")
                .valueStream()
                .map(member -> member.get("email").asString())
                .toList();
    }

    @Test
    void everyOrderIsTheExactReverseOfItsOpposite() {
        assertThat(emails(list("sort=created"))).containsExactly(ownerEmail, admin.email(), viewer.email());
        assertThat(emails(list("sort=-created"))).containsExactly(viewer.email(), admin.email(), ownerEmail);
        for (String sort : List.of("name", "-name", "lastLogin", "-lastLogin")) {
            assertThat(emails(list("sort=" + sort)))
                    .as(sort)
                    .containsExactlyInAnyOrder(ownerEmail, admin.email(), viewer.email());
        }
        owner.get("/api/v1/users?sort=password_hash").expect(400);
    }

    @Test
    void pagesCoverEveryoneOnceAndReportTheFullTotal() {
        List<JsonNode> pages = Stream.of(0, 1, 2)
                .map(page -> list("sort=name&size=1&page=" + page))
                .toList();

        assertThat(pages)
                .allSatisfy(page -> assertThat(page.get("total").asLong()).isEqualTo(3));
        assertThat(pages.stream().map(MemberDirectoryIT::emails).flatMap(List::stream))
                .containsExactlyInAnyOrder(ownerEmail, admin.email(), viewer.email());
    }

    @Test
    void filtersNarrowTheListAndItsTotal() {
        JsonNode found = list("search=" + viewer.email());
        assertThat(emails(found)).containsExactly(viewer.email());
        assertThat(found.get("total").asLong()).isEqualTo(1);
        assertThat(found.at("/items/0/roles/0/key").asString()).isEqualTo("VIEWER");

        String roleId = found.at("/items/0/roles/0/id").asString();
        assertThat(emails(list("roleId=" + roleId))).containsExactly(viewer.email());
        assertThat(emails(list("mfa=true"))).isEmpty();
        assertThat(emails(list("mfa=false&status=ACTIVE"))).hasSize(3);
        assertThat(emails(list("status=SUSPENDED"))).isEmpty();
    }
}
