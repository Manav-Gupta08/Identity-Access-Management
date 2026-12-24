package com.iam.support;

import com.iam.support.Browser.Response;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Adds what is needed to act as an OAuth client. */
public abstract class OAuthIntegrationTest extends IntegrationTest {

    protected static final String REDIRECT = "https://app.example.test/callback";
    protected static final String SIGNED_OUT = "https://app.example.test/signed-out";
    protected static final String VERIFIER = (UUID.randomUUID() + "-" + UUID.randomUUID()).replace("-", "a");

    protected record App(UUID id, UUID clientUuid, String clientId, String secret) {}

    protected static Map<String, Object> applicationSettings(String name) {
        Map<String, Object> settings = new HashMap<>();
        settings.put("name", name);
        settings.put("assignmentRequired", false);
        settings.put("requiredAssuranceLevel", 1);
        settings.put("allowedAuthMethods", List.of());
        return settings;
    }

    protected static Map<String, Object> clientSettings(List<String> scopes) {
        Map<String, Object> settings = new HashMap<>();
        settings.put("name", "Test client");
        settings.put("authMethod", "client_secret_basic");
        settings.put("scopes", scopes);
        settings.put("redirectUris", List.of(REDIRECT));
        settings.put("postLogoutRedirectUris", List.of(SIGNED_OUT));
        settings.put("requireConsent", false);
        settings.put("accessTokenTtlSeconds", 300);
        settings.put("refreshTokenTtlSeconds", 86_400);
        return settings;
    }

    protected static App newApp(
            Tenant tenant, String type, Map<String, Object> application, Map<String, Object> client) {
        Browser owner = tenant.owner().browser();
        UUID id = UUID.fromString(owner.post("/api/v1/applications", Map.of("type", type, "settings", application))
                .expect(201)
                .text("id"));
        return newClient(tenant, id, client);
    }

    protected static App newClient(Tenant tenant, UUID applicationId, Map<String, Object> client) {
        JsonNode created = tenant.owner()
                .browser()
                .post("/api/v1/applications/" + applicationId + "/clients", client)
                .expect(201)
                .json();
        return new App(
                applicationId,
                UUID.fromString(created.at("/client/id").asString()),
                created.at("/client/clientId").asString(),
                created.path("clientSecret").asString(null));
    }

    protected static App newWebApp(Tenant tenant) {
        return newApp(
                tenant,
                "WEB",
                applicationSettings(unique("Web app")),
                clientSettings(List.of("openid", "profile", "email", "roles", "offline_access")));
    }

    /** An application whose client acts for itself. */
    protected static App newMachine(Tenant tenant, String... scopes) {
        Map<String, Object> client = clientSettings(List.of(scopes));
        client.put("redirectUris", List.of());
        client.put("postLogoutRedirectUris", List.of());
        return newApp(tenant, "MACHINE", applicationSettings(unique("Service")), client);
    }

    protected static String challenge(String verifier) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    protected static Map<String, String> authorizationRequest(App app, String scope) {
        Map<String, String> request = new LinkedHashMap<>();
        request.put("response_type", "code");
        request.put("client_id", app.clientId());
        request.put("redirect_uri", REDIRECT);
        request.put("scope", scope);
        request.put("state", "state-value");
        request.put("nonce", "nonce-value");
        request.put("code_challenge", challenge(VERIFIER));
        request.put("code_challenge_method", "S256");
        return request;
    }

    protected static Response authorize(Browser browser, Map<String, String> request) {
        return browser.get("/oauth2/authorize?" + Browser.encode(request));
    }

    /** Parameters of the redirect a response points to. */
    protected static Map<String, String> redirectParameters(Response response) {
        String query = URI.create(response.expect(302).header("Location")).getRawQuery();
        return query == null
                ? Map.of()
                : Arrays.stream(query.split("&"))
                        .map(pair -> pair.split("=", 2))
                        .collect(Collectors.toMap(
                                pair -> pair[0], pair -> URLDecoder.decode(pair[1], StandardCharsets.UTF_8)));
    }

    protected static String code(Browser browser, App app, String scope) {
        Map<String, String> parameters = redirectParameters(authorize(browser, authorizationRequest(app, scope)));
        if (!parameters.containsKey("code")) {
            throw new AssertionError("No code issued: " + parameters);
        }
        return parameters.get("code");
    }

    protected Browser backChannel(App app) {
        Browser client = browser();
        if (app.secret() != null) {
            client.header("Authorization", "Basic " + basic(app.clientId(), app.secret()));
        }
        return client;
    }

    private static String basic(String user, String password) {
        return Base64.getEncoder().encodeToString((user + ":" + password).getBytes(StandardCharsets.UTF_8));
    }

    protected Response redeem(App app, String code) {
        return backChannel(app)
                .form(
                        "/oauth2/token",
                        Map.of(
                                "grant_type", "authorization_code",
                                "code", code,
                                "redirect_uri", REDIRECT,
                                "code_verifier", VERIFIER));
    }

    protected Response refresh(App app, String refreshToken) {
        return backChannel(app)
                .form("/oauth2/token", Map.of("grant_type", "refresh_token", "refresh_token", refreshToken));
    }

    protected Response clientCredentials(App app, String scope) {
        return backChannel(app).form("/oauth2/token", Map.of("grant_type", "client_credentials", "scope", scope));
    }

    protected Browser bearer(String token) {
        return browser().header("Authorization", "Bearer " + token);
    }

    protected static JsonNode claims(String jwt) {
        return JsonMapper.shared().readTree(Base64.getUrlDecoder().decode(jwt.split("\\.")[1]));
    }
}
