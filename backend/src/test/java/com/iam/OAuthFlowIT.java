package com.iam;

import static org.assertj.core.api.Assertions.assertThat;

import com.iam.support.Browser;
import com.iam.support.Browser.Response;
import com.iam.support.OAuthIntegrationTest;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

class OAuthFlowIT extends OAuthIntegrationTest {

    private static final String SCOPES = "openid profile email roles offline_access";

    private Tenant tenant;
    private App app;
    private Browser user;

    @BeforeEach
    void application() {
        tenant = newTenant();
        app = newWebApp(tenant);
        user = tenant.owner().browser();
    }

    private JsonNode tokens(String scope) {
        return redeem(app, code(user, app, scope)).expect(200).json();
    }

    /** Moves a token's whole lifetime into the past. */
    private static void expire(App app, String token) {
        DATABASE.sql("UPDATE oauth_authorizations SET %1$s_issued_at = %1$s_issued_at - interval '1 day', "
                                .formatted(token)
                        + "%1$s_expires_at = %1$s_expires_at - interval '1 day' WHERE client_id = :id".formatted(token))
                .param("id", app.clientUuid())
                .update();
    }

    @Test
    void aCompleteSignInYieldsVerifiableTokens() {
        JsonNode tokens = tokens(SCOPES);
        JsonNode id = claims(tokens.get("id_token").asString());
        JsonNode access = claims(tokens.get("access_token").asString());

        assertThat(id.get("iss").asString()).isEqualTo(ISSUER);
        assertThat(id.get("sub").asString()).isEqualTo(tenant.owner().id().toString());
        assertThat(id.get("aud").toString()).contains(app.clientId());
        assertThat(id.get("nonce").asString()).isEqualTo("nonce-value");
        assertThat(id.get("email").asString()).isEqualTo(tenant.owner().email());
        assertThat(id.get("org_id").asString()).isEqualTo(tenant.id().toString());
        assertThat(id.get("acr").asString()).isEqualTo("urn:iam:aal:1");
        assertThat(id.get("amr").toString()).isEqualTo("[\"pwd\"]");
        assertThat(id.get("roles").toString()).isEqualTo("[\"OWNER\"]");
        assertThat(id.has("sid")).isTrue();
        assertThat(id.get("auth_time").asLong()).isPositive();
        assertThat(access.has("email"))
                .as("access tokens carry no contact details")
                .isFalse();
        assertThat(access.get("aud").toString()).contains(app.clientId()).doesNotContain("urn:iam:api");

        JsonNode info = bearer(tokens.get("access_token").asString())
                .get("/userinfo")
                .expect(200)
                .json();
        assertThat(info.get("sub")).isEqualTo(id.get("sub"));
        assertThat(info.get("email").asString()).isEqualTo(tenant.owner().email());
    }

    @Test
    void tokensAreStoredOnlyAsHashes() {
        JsonNode tokens = tokens(SCOPES);

        for (String name : List.of("access_token", "refresh_token", "id_token")) {
            assertThat(DATABASE.sql("""
                            SELECT (SELECT count(*) FROM oauth_authorizations g WHERE g::text LIKE '%' || :token || '%')
                                 + (SELECT count(*) FROM refresh_tokens r WHERE r::text LIKE '%' || :token || '%')
                            """)
                            .param("token", tokens.get(name).asString())
                            .query(Long.class)
                            .single())
                    .as(name)
                    .isZero();
        }
    }

    @Test
    void grantedClaimsFollowTheScopes() {
        JsonNode id = claims(tokens("openid").get("id_token").asString());

        assertThat(id.has("email")).isFalse();
        assertThat(id.has("name")).isFalse();
        assertThat(id.has("roles")).isFalse();
    }

    @Test
    void anUnregisteredRedirectAddressIsNeverFollowed() {
        for (String address : List.of(
                "https://evil.example.test/callback",
                REDIRECT + "/extra",
                REDIRECT + "?x=1",
                "https://app.example.test.evil.test/callback",
                "javascript:alert(1)")) {
            Map<String, String> request = authorizationRequest(app, "openid");
            request.put("redirect_uri", address);

            Response response = authorize(user, request);

            assertThat(response.header("Location"))
                    .as(address)
                    .startsWith("/authorization-error")
                    .doesNotContain("evil");
        }
    }

    @Test
    void pkceIsMandatoryEvenForConfidentialClients() {
        Map<String, String> plain = authorizationRequest(app, "openid");
        plain.remove("code_challenge");
        plain.remove("code_challenge_method");
        assertThat(redirectParameters(authorize(user, plain))).containsEntry("error", "invalid_request");

        Map<String, String> weak = authorizationRequest(app, "openid");
        weak.put("code_challenge", VERIFIER);
        weak.put("code_challenge_method", "plain");
        assertThat(redirectParameters(authorize(user, weak))).containsEntry("error", "invalid_request");

        assertThat(backChannel(app)
                        .form(
                                "/oauth2/token",
                                Map.of(
                                        "grant_type",
                                        "authorization_code",
                                        "code",
                                        code(user, app, "openid"),
                                        "redirect_uri",
                                        REDIRECT,
                                        "code_verifier",
                                        "x".repeat(50)))
                        .text("error"))
                .isEqualTo("invalid_grant");
    }

    @Test
    void aCodeWorksOnceAndReuseEndsWhatItIssued() {
        String code = code(user, app, SCOPES);
        String access = redeem(app, code).expect(200).text("access_token");

        assertThat(redeem(app, code).text("error")).isEqualTo("invalid_grant");
        assertThat(bearer(access).get("/userinfo").status()).isEqualTo(401);
    }

    @Test
    void aCodeExpiresAndBelongsToOneClient() {
        App other = newWebApp(tenant);
        assertThat(redeem(other, code(user, app, "openid")).text("error")).isEqualTo("invalid_grant");

        String code = code(user, app, "openid");
        expire(app, "code");
        assertThat(redeem(app, code).text("error")).isEqualTo("invalid_grant");
    }

    @Test
    void refreshingRotatesTheTokenAndReuseEndsTheWholeGrant() {
        JsonNode first = tokens(SCOPES);
        String stolen = first.get("refresh_token").asString();
        JsonNode second = refresh(app, stolen).expect(200).json();
        assertThat(second.get("refresh_token")).isNotEqualTo(first.get("refresh_token"));
        String current =
                refresh(app, second.get("refresh_token").asString()).expect(200).text("refresh_token");

        assertThat(refresh(app, stolen).text("error")).isEqualTo("invalid_grant");

        assertThat(refresh(app, current).text("error"))
                .as("the legitimate token after reuse was detected")
                .isEqualTo("invalid_grant");
        assertThat(user.get("/api/v1/audit-events?type=REFRESH_TOKEN_REUSED")
                        .expect(200)
                        .json()
                        .at("/items/0/severity")
                        .asString())
                .isEqualTo("CRITICAL");
    }

    @Test
    void aRevokedRefreshTokenStaysRevoked() {
        String token = tokens(SCOPES).get("refresh_token").asString();
        backChannel(app).form("/oauth2/revoke", Map.of("token", token)).expect(200);

        assertThat(refresh(app, token).text("error")).isEqualTo("invalid_grant");
    }

    @Test
    void noRefreshTokenWithoutOfflineAccess() {
        assertThat(tokens("openid profile").has("refresh_token")).isFalse();
    }

    @Test
    void expiredAccessTokensAreRefused() {
        String token = tokens("openid email").get("access_token").asString();
        expire(app, "access_token");

        assertThat(bearer(token).get("/userinfo").status()).isEqualTo(401);
    }

    @Test
    void signingOutOrBeingSuspendedEndsRefreshing() {
        Person member = newMember(tenant, "MEMBER");
        String afterLogout = redeem(app, code(member.browser(), app, SCOPES)).text("refresh_token");
        member.browser().post("/api/v1/auth/logout", null).expect(204);
        assertThat(refresh(app, afterLogout).text("error")).isEqualTo("invalid_grant");

        signIn(member.browser(), member.email());
        String afterSuspension =
                redeem(app, code(member.browser(), app, SCOPES)).text("refresh_token");
        user.post("/api/v1/users/" + member.id() + "/suspend", null).expect(200);
        assertThat(refresh(app, afterSuspension).text("error")).isEqualTo("invalid_grant");
    }

    @Test
    void anApplicationWithAssignmentsAdmitsOnlyThoseAssigned() {
        Map<String, Object> settings = applicationSettings(unique("Restricted"));
        settings.put("assignmentRequired", true);
        App restricted = newApp(tenant, "WEB", settings, clientSettings(List.of("openid", "roles", "offline_access")));
        Person member = newMember(tenant, "MEMBER");
        assertThat(redirectParameters(authorize(member.browser(), authorizationRequest(restricted, "openid"))))
                .containsEntry("error", "access_denied")
                .containsEntry("state", "state-value")
                .doesNotContainKey("code");

        user.post(
                        "/api/v1/applications/" + restricted.id() + "/permissions",
                        Map.of("key", "invoices.read", "description", "Read invoices"))
                .expect(201);
        String role = user.post(
                        "/api/v1/roles",
                        Map.of(
                                "applicationId",
                                restricted.id(),
                                "key",
                                "ACCOUNTANT",
                                "name",
                                "Accountant",
                                "permissions",
                                List.of("invoices.read")))
                .expect(201)
                .text("id");
        String path = "/api/v1/users/" + member.id() + "/roles";
        user.put(path, Map.of("roleIds", List.of(roleId(tenant, "MEMBER"), role)))
                .expect(200);

        JsonNode tokens = redeem(restricted, code(member.browser(), restricted, "openid roles offline_access"))
                .expect(200)
                .json();
        JsonNode access = claims(tokens.get("access_token").asString());
        assertThat(access.get("roles").toString()).contains("ACCOUNTANT");
        assertThat(access.get("permissions").toString()).isEqualTo("[\"invoices.read\"]");

        user.put(path, Map.of("roleIds", List.of(roleId(tenant, "MEMBER")))).expect(200);
        assertThat(refresh(restricted, tokens.get("refresh_token").asString()).text("error"))
                .as("refreshing after the assignment was removed")
                .isEqualTo("invalid_grant");
    }

    @Test
    void outsidersAreSentToSignInToTheRightOrganization() {
        Response response = authorize(newTenant().owner().browser(), authorizationRequest(app, "openid"));

        assertThat(response.header("Location")).startsWith("/login?").contains("organization=" + tenant.slug());
    }

    @Test
    void silentRequestsNeverShowAScreen() {
        Map<String, String> silent = authorizationRequest(app, "openid");
        silent.put("prompt", "none");

        assertThat(redirectParameters(authorize(browser(), silent))).containsEntry("error", "login_required");
        assertThat(redirectParameters(authorize(user, silent))).containsKey("code");
    }

    @Test
    void askingForAFreshSignInIsHonouredExactlyOnce() {
        Map<String, String> request = authorizationRequest(app, "openid");
        request.put("prompt", "login");
        String location = authorize(user, request).expect(302).header("Location");
        assertThat(location).startsWith("/step-up?continue=");
        String resume = redirectParameters(authorize(user, request)).get("continue");

        assertThat(user.get(resume).header("Location"))
                .as("returning without having signed in again")
                .startsWith("/step-up?");
        user.post("/api/v1/auth/step-up", Map.of("method", "PASSWORD", "value", PASSWORD))
                .expect(204);
        assertThat(redirectParameters(user.get(resume))).containsKey("code");
    }

    @Test
    void consentIsAskedOnceAndCanBeWithdrawn() {
        Map<String, Object> client = clientSettings(List.of("openid", "profile", "email", "offline_access"));
        client.put("requireConsent", true);
        App careful = newApp(tenant, "WEB", applicationSettings(unique("Careful")), client);
        Map<String, String> request = authorizationRequest(careful, "openid profile offline_access");

        Response asked = authorize(user, request);
        assertThat(asked.header("Location")).startsWith(ISSUER + "/consent?");
        Map<String, String> consent = redirectParameters(asked);
        assertThat(consent).containsKeys("client_id", "scope", "state");
        assertThat(user.get("/api/v1/me/consent-request?"
                                + Browser.encode(Map.of("clientId", careful.clientId(), "scope", consent.get("scope"))))
                        .expect(200)
                        .json()
                        .get("scopes")
                        .toString())
                .contains("profile");
        Response approved = user.send(
                "POST",
                "/oauth2/authorize",
                Browser.encode(Map.of("client_id", careful.clientId(), "state", consent.get("state")))
                        + "&scope=profile&scope=offline_access",
                "application/x-www-form-urlencoded");
        String refreshToken = redeem(careful, redirectParameters(approved).get("code"))
                .expect(200)
                .text("refresh_token");
        assertThat(redirectParameters(authorize(user, request)))
                .as("second time")
                .containsKey("code");

        user.delete("/api/v1/me/applications/" + careful.id() + "/consent").expect(204);

        assertThat(refresh(careful, refreshToken).text("error")).isEqualTo("invalid_grant");
        assertThat(redirectParameters(authorize(user, request)))
                .as("after withdrawal")
                .doesNotContainKey("code");
    }

    @Test
    void anApplicationCanSignTheUserOut() {
        String idToken = tokens("openid").get("id_token").asString();

        Response response = user.get("/connect/logout?"
                + Browser.encode(Map.of(
                        "id_token_hint", idToken, "post_logout_redirect_uri", SIGNED_OUT, "state", "bye & thanks")));

        assertThat(response.header("Location"))
                .as(response.toString())
                .isEqualTo(SIGNED_OUT + "?state=bye%20%26%20thanks");
        assertThat(user.get("/api/v1/me").status()).isEqualTo(401);
    }

    @Test
    void logoutReturnsOnlyToRegisteredAddresses() {
        String idToken = tokens("openid").get("id_token").asString();

        Response response = user.get("/connect/logout?"
                + Browser.encode(
                        Map.of("id_token_hint", idToken, "post_logout_redirect_uri", "https://evil.example.test")));

        assertThat(response.status()).isEqualTo(400);
        assertThat(response.header("Location")).isNull();
    }

    @Test
    void aDisabledApplicationOrRevokedClientStopsWorkingAtOnce() {
        String token = tokens(SCOPES).get("refresh_token").asString();
        user.post("/api/v1/applications/" + app.id() + "/disable", null).expect(200);
        assertThat(refresh(app, token).text("error")).isEqualTo("invalid_client");
        assertThat(authorize(user, authorizationRequest(app, "openid")).header("Location"))
                .startsWith("/authorization-error");

        user.post("/api/v1/applications/" + app.id() + "/enable", null).expect(200);
        user.delete("/api/v1/applications/" + app.id() + "/clients/" + app.clientUuid())
                .expect(204);
        assertThat(refresh(app, token).text("error")).isEqualTo("invalid_client");
    }

    @Test
    void rotatingASecretRetiresTheOldOne() {
        String fresh = user.post("/api/v1/applications/" + app.id() + "/clients/" + app.clientUuid() + "/secret", null)
                .expect(200)
                .text("clientSecret");

        assertThat(redeem(app, code(user, app, "openid")).text("error")).isEqualTo("invalid_client");
        App updated = new App(app.id(), app.clientUuid(), app.clientId(), fresh);
        redeem(updated, code(user, updated, "openid")).expect(200);
    }

    @Test
    void aSinglePageAppUsesNoSecretAndMayCallFromItsOrigin() {
        Map<String, Object> client = clientSettings(List.of("openid"));
        client.put("authMethod", "none");
        App spa = newApp(tenant, "SPA", applicationSettings(unique("SPA")), client);
        assertThat(spa.secret()).isNull();

        Response response = browser()
                .form(
                        "/oauth2/token",
                        Map.of(
                                "grant_type",
                                "authorization_code",
                                "client_id",
                                spa.clientId(),
                                "code",
                                code(user, spa, "openid"),
                                "redirect_uri",
                                REDIRECT,
                                "code_verifier",
                                VERIFIER));
        assertThat(response.expect(200).json().has("access_token")).isTrue();
    }

    @Test
    void introspectionAnswersOnlyWithinTheOrganization() {
        String token = tokens("openid").get("access_token").asString();
        App stranger = newWebApp(newTenant());

        assertThat(backChannel(app)
                        .form("/oauth2/introspect", Map.of("token", token))
                        .json()
                        .get("active")
                        .asBoolean())
                .isTrue();
        assertThat(backChannel(stranger)
                        .form("/oauth2/introspect", Map.of("token", token))
                        .body())
                .isEqualTo("{\"active\":false}");
    }

    @Test
    void machinesCallTheApiWithinTheirScopes() {
        App service = newMachine(tenant, "users.read", "users.create");
        String token = clientCredentials(service, "users.read").expect(200).text("access_token");

        assertThat(bearer(token)
                        .get("/api/v1/users")
                        .expect(200)
                        .json()
                        .get("total")
                        .asLong())
                .isPositive();
        assertThat(bearer(token).get("/api/v1/roles").code()).isEqualTo("access_denied");
        assertThat(bearer(token).get("/api/v1/me").status())
                .as("has no account")
                .isBetween(401, 403);
        assertThat(clientCredentials(service, "policies.manage").text("error")).isEqualTo("invalid_scope");

        user.delete("/api/v1/applications/" + service.id() + "/clients/" + service.clientUuid())
                .expect(204);
        assertThat(bearer(token).get("/api/v1/users").status())
                .as("before the token expires")
                .isEqualTo(401);
    }

    @Test
    void machinesCannotPerformStepUpOperations() {
        App service = newMachine(tenant, "roles.manage", "roles.read");
        String token = clientCredentials(service, "roles.manage roles.read")
                .expect(200)
                .text("access_token");
        bearer(token).get("/api/v1/roles").expect(200);

        assertThat(bearer(token)
                        .post("/api/v1/roles", Map.of("key", "BOT", "name", "Bot", "permissions", List.of()))
                        .code())
                .isEqualTo("access_denied");
    }

    @Test
    void tokensIssuedToApplicationsDoNotOpenTheManagementApi() {
        JsonNode tokens = tokens(SCOPES);

        assertThat(bearer(tokens.get("access_token").asString())
                        .get("/api/v1/users")
                        .status())
                .isEqualTo(401);
        assertThat(bearer(tokens.get("id_token").asString())
                        .get("/api/v1/users")
                        .status())
                .isEqualTo(401);
        assertThat(bearer("not.a.token").get("/api/v1/users").status()).isEqualTo(401);
    }

    @Test
    void discoveryDescribesWhatIsActuallyOffered() {
        JsonNode metadata =
                browser().get("/.well-known/openid-configuration").expect(200).json();

        assertThat(metadata.get("issuer").asString()).isEqualTo(ISSUER);
        assertThat(metadata.get("code_challenge_methods_supported").toString()).isEqualTo("[\"S256\"]");
        assertThat(metadata.get("grant_types_supported").toString())
                .isEqualTo("[\"authorization_code\",\"refresh_token\",\"client_credentials\"]");
        assertThat(metadata.has("dpop_signing_alg_values_supported")).isFalse();
        for (String document : List.of("openid-configuration", "oauth-authorization-server")) {
            assertThat(browser()
                            .get("/.well-known/" + document)
                            .expect(200)
                            .json()
                            .get("token_endpoint_auth_methods_supported")
                            .toString())
                    .as(document)
                    .isEqualTo("[\"client_secret_basic\",\"client_secret_post\",\"none\"]");
        }
        JsonNode key = browser().get("/oauth2/jwks").expect(200).json().at("/keys/0");
        assertThat(key.get("kty").asString()).isEqualTo("RSA");
        assertThat(key.has("d")).as("private exponent").isFalse();
    }

    @Test
    void dangerousRedirectAddressesCannotBeRegistered() {
        for (String address : List.of(
                "http://app.example.test/cb",
                "https://app.example.test/cb#x",
                "javascript:x",
                "https://*.example.test/cb")) {
            Map<String, Object> client = clientSettings(List.of("openid"));
            client.put("redirectUris", List.of(address));

            assertThat(user.post("/api/v1/applications/" + app.id() + "/clients", client)
                            .code())
                    .as(address)
                    .isEqualTo("validation_failed");
        }
    }
}
