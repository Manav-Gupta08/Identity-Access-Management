package com.iam;

import static org.assertj.core.api.Assertions.assertThat;

import com.iam.support.Browser;
import com.iam.support.Browser.Response;
import com.iam.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** The pages here stand in for the built console; what matters is how they are delivered. */
class ConsoleIT extends IntegrationTest {

    private static final String LOGIN = "/api/v1/auth/login";

    @ParameterizedTest
    @ValueSource(strings = {"/", "/index.html", "/login", "/users/0197c1f2/sessions", "/no/such/page"})
    void everyAddressOfTheConsoleOpensItsEntryPage(String path) {
        Response page = browser().get(path).expect(200);

        assertThat(page.body()).contains("<title>Console</title>");
        assertThat(page.header("Content-Type")).startsWith("text/html");
        assertThat(page.header("Cache-Control")).isEqualTo("no-cache");
        assertThat(page.header("Content-Security-Policy"))
                .contains("default-src 'none'", "script-src 'self';", "frame-ancestors 'none'", "form-action 'self'")
                .doesNotContain("unsafe");
        assertThat(page.header("X-Frame-Options")).isEqualTo("DENY");
        assertThat(page.header("X-Content-Type-Options")).isEqualTo("nosniff");
        assertThat(page.header("Referrer-Policy")).isEqualTo("no-referrer");
        assertThat(page.header("Cross-Origin-Opener-Policy")).isEqualTo("same-origin");
    }

    @Test
    void onlyTheConsentPageMaySubmitItsFormElsewhere() {
        Response page = browser().get("/consent?client_id=any").expect(200);

        assertThat(page.header("Content-Security-Policy"))
                .contains("default-src 'none'")
                .doesNotContain("form-action");
    }

    @Test
    void assetsAreKeptForGoodAndSentCompressed() {
        Response plain = browser().get("/assets/app-3f2a.js").expect(200);
        assertThat(plain.header("Cache-Control")).contains("max-age=31536000", "public", "immutable");
        assertThat(plain.header("Content-Encoding")).isNull();

        Response compressed = browser()
                .header("Accept-Encoding", "gzip")
                .get("/assets/app-3f2a.js")
                .expect(200);
        assertThat(compressed.header("Content-Encoding")).isEqualTo("gzip");
        assertThat(compressed.header("Vary")).contains("Accept-Encoding");
        assertThat(compressed.header("Content-Type")).contains("javascript");
    }

    /** A page in place of a missing script or endpoint would only hide the mistake. */
    @ParameterizedTest
    @ValueSource(strings = {"/assets/gone-1234.js", "/oauth2/unknown", "/.well-known/unknown", "/actuator/health"})
    void programsAreToldThatSomethingIsMissing(String path) {
        Response response = browser().get(path).expect(404);

        assertThat(response.code()).isEqualTo("not_found");
        assertThat(response.header("Cache-Control")).doesNotContain("immutable");
    }

    @Test
    void pagesCanOnlyBeRead() {
        assertThat(browser()
                        .send("POST", "/login", "a=b", "application/x-www-form-urlencoded")
                        .status())
                .isEqualTo(403);
    }

    @Test
    void anOversizedBodyIsRefusedBeforeItIsUnderstood() {
        Browser browser = browser();
        browser.get("/api/v1/auth/session").expect(200);
        String login = "{\"email\":\"nobody@example.test\",\"password\":\"irrelevant\"}";

        assertThat(browser.send("POST", LOGIN, login, "application/json").status())
                .isEqualTo(401);
        assertThat(browser.send("POST", LOGIN, " ".repeat(300_000) + login, "application/json")
                        .status())
                .isEqualTo(400);
    }
}
