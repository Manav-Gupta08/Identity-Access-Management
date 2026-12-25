package com.iam;

import static org.assertj.core.api.Assertions.assertThat;

import com.iam.support.Browser;
import com.iam.support.Browser.Response;
import com.iam.support.OAuthIntegrationTest;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

class InsightIT extends OAuthIntegrationTest {

    private Tenant tenant;
    private Browser owner;

    @BeforeEach
    void organization() {
        tenant = newTenant();
        owner = tenant.owner().browser();
    }

    private static long sum(JsonNode buckets, String field) {
        return StreamSupport.stream(buckets.spliterator(), false)
                .mapToLong(bucket -> bucket.get(field).asLong())
                .sum();
    }

    @Test
    void theDashboardCountsWhatIsReallyThere() {
        Person member = newMember(tenant, "MEMBER");
        newWebApp(tenant);
        browser()
                .post("/api/v1/auth/login", Map.of("email", member.email(), "password", "wrong"))
                .expect(401);

        JsonNode overview = owner.get("/api/v1/dashboard").expect(200).json();
        JsonNode counts = overview.get("counts");

        assertThat(counts.get("totalMembers").asLong()).isEqualTo(2);
        assertThat(counts.get("activeMembers").asLong()).isEqualTo(2);
        assertThat(counts.get("applications").asLong()).isEqualTo(1);
        assertThat(counts.get("activeSessions").asLong()).isEqualTo(2);
        assertThat(sum(overview.get("signIns"), "succeeded")).isEqualTo(2);
        assertThat(sum(overview.get("signIns"), "failed")).isEqualTo(1);
        assertThat(overview.get("signIns")).hasSize(28);
    }

    @Test
    void theSecurityOverviewShowsFailuresAndLockouts() {
        Person member = newMember(tenant, "MEMBER");
        Browser guesser = browser().from("192.0.2.77");
        for (int i = 0; i < 5; i++) {
            guesser.post("/api/v1/auth/login", Map.of("email", member.email(), "password", "wrong"));
        }

        for (String window : List.of("DAY", "WEEK", "MONTH")) {
            JsonNode security = owner.get("/api/v1/dashboard/security?window=" + window)
                    .expect(200)
                    .json();
            assertThat(security.get("lockouts").asLong()).as(window).isEqualTo(1);
            assertThat(security.get("lockedAccounts").asLong()).isEqualTo(1);
            assertThat(security.get("suspiciousEvents").asLong())
                    .as("the total agrees with the events listed beneath it")
                    .isEqualTo(security.get("suspicious").size());
            assertThat(security.at("/failureReasons/0/label").asString()).isEqualTo("wrong_password");
            assertThat(security.at("/failureSources/0/label").asString()).isEqualTo("192.0.2.77");
            assertThat(security.at("/failureSources/0/count").asLong()).isEqualTo(5);
        }
    }

    @Test
    void theAuditLogPagesWithoutGapsOrRepeats() {
        for (int i = 0; i < 7; i++) {
            owner.post("/api/v1/roles", Map.of("key", "ROLE_" + i, "name", "Role " + i, "permissions", List.of()))
                    .expect(201);
        }
        Set<String> seen = new HashSet<>();
        String cursor = null;
        int pages = 0;
        do {
            JsonNode page = owner.get("/api/v1/audit-events?type=ROLE_CREATED&limit=3"
                            + (cursor == null ? "" : "&cursor=" + cursor))
                    .expect(200)
                    .json();
            page.get("items")
                    .forEach(event ->
                            assertThat(seen.add(event.get("id").asString())).isTrue());
            cursor = page.path("nextCursor").asString(null);
            pages++;
        } while (cursor != null);

        assertThat(seen).hasSize(7);
        assertThat(pages).isEqualTo(3);
        assertThat(owner.get("/api/v1/audit-events?cursor=garbage").code()).isEqualTo("validation_failed");
    }

    @Test
    void eventsCanBeSearchedAndFiltered() {
        Person member = newMember(tenant, "MEMBER");
        owner.post("/api/v1/users/" + member.id() + "/suspend", null).expect(200);

        JsonNode items = owner.get("/api/v1/audit-events?category=IDENTITY&severity=WARNING&search=" + member.email())
                .expect(200)
                .json()
                .get("items");

        assertThat(items).hasSize(1);
        assertThat(items.get(0).get("type").asString()).isEqualTo("USER_SUSPENDED");
        assertThat(items.get(0).get("actor").asString())
                .isEqualTo(tenant.owner().email());
        assertThat(owner.get("/api/v1/audit-events?search=%25")
                        .expect(200)
                        .json()
                        .get("items"))
                .as("a wildcard is searched for literally")
                .isEmpty();
        assertThat(owner.get("/api/v1/users/" + member.id() + "/activity")
                        .expect(200)
                        .json()
                        .get("items"))
                .hasSizeGreaterThanOrEqualTo(2);
    }

    @Test
    void exportsAreCompleteSafeForSpreadsheetsAndAudited() {
        String formula = "=HYPERLINK(\"http://evil.test\")";
        owner.post("/api/v1/applications", Map.of("type", "WEB", "settings", applicationSettings(formula)))
                .expect(201);

        Response csv = owner.get("/api/v1/audit-events/export?format=CSV").expect(200);
        Response json = owner.get("/api/v1/audit-events/export?format=JSON").expect(200);

        assertThat(csv.header("Content-Type")).startsWith("text/csv");
        assertThat(csv.header("Content-Disposition")).contains("attachment");
        assertThat(csv.body()).startsWith("id,occurred_at").contains("\"'=HYPERLINK(\"\"");
        assertThat(json.body().lines().count()).isGreaterThan(1);
        assertThat(json.body().lines()).allMatch(line -> line.startsWith("{") && line.endsWith("}"));
        assertThat(owner.get("/api/v1/audit-events?type=AUDIT_EXPORTED").json().get("items"))
                .hasSize(2);
    }

    @Test
    void nothingSecretReachesTheAuditLog() {
        App app = newWebApp(tenant);
        String refreshToken = redeem(app, code(owner, app, "openid offline_access"))
                .expect(200)
                .text("refresh_token");
        refresh(app, refreshToken).expect(200);

        String log = DATABASE.sql("SELECT string_agg(e::text, ' ') FROM audit_events e WHERE organization_id = :id")
                .param("id", tenant.id())
                .query(String.class)
                .single();

        assertThat(log).doesNotContain(app.secret(), refreshToken, PASSWORD);
    }

    @Test
    void peopleSeeTheirOwnSignIns() {
        Person member = newMember(tenant, "MEMBER");

        JsonNode items =
                member.browser().get("/api/v1/me/sign-ins").expect(200).json().get("items");

        assertThat(StreamSupport.stream(items.spliterator(), false)
                        .map(event -> event.get("user").asString())
                        .collect(Collectors.toSet()))
                .containsExactly(member.email());
    }

    @Test
    void theApiDescriptionStatesWhatEachOperationDemands() {
        JsonNode paths = owner.get("/api/v1/openapi").expect(200).json().get("paths");

        assertThat(paths.at("/~1api~1v1~1roles/post/x-access").asString()).isEqualTo("roles.manage");
        assertThat(paths.at("/~1api~1v1~1auth~1login/post/x-access").asString()).isEqualTo("public");
        assertThat(paths.properties())
                .allSatisfy(path -> assertThat(path.getValue().properties())
                        .allSatisfy(operation -> assertThat(operation.getValue().has("x-access"))
                                .as(operation.getKey() + " " + path.getKey())
                                .isTrue()));
    }
}
