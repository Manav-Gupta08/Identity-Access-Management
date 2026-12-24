package com.iam.support;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A browser as far as the server can tell: it keeps cookies, echoes the CSRF token and has its own address. It never
 * follows redirects, so tests can look at them.
 */
public final class Browser {

    private static final HttpClient HTTP =
            HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build();
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final SecureRandom RANDOM = new SecureRandom();

    private final String baseUrl;
    private final Map<String, String> cookies = new LinkedHashMap<>();
    private final Map<String, String> headers = new LinkedHashMap<>();

    public Browser(String baseUrl) {
        this.baseUrl = baseUrl;
        from("198.%d.%d.%d".formatted(18 + RANDOM.nextInt(2), RANDOM.nextInt(256), 1 + RANDOM.nextInt(254)));
        header(
                "User-Agent",
                "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 Chrome/140.0 Safari/537.36");
    }

    public record Response(int status, HttpResponse<String> raw) {

        public JsonNode json() {
            return JSON.readTree(raw.body());
        }

        /** The machine-readable error code, or null. */
        public String code() {
            JsonNode code = raw.body().startsWith("{") ? json().get("code") : null;
            return code == null ? null : code.asString();
        }

        public String text(String field) {
            JsonNode value = json().get(field);
            return value == null || value.isNull() ? null : value.asString();
        }

        public String header(String name) {
            return raw.headers().firstValue(name).orElse(null);
        }

        public String body() {
            return raw.body();
        }

        /** Fails with the response body in the message, which usually explains the problem. */
        public Response expect(int expected) {
            if (status != expected) {
                throw new AssertionError(
                        "Expected " + expected + " from " + raw.request().method() + " "
                                + raw.request().uri() + " but got " + status + ": " + raw.body());
            }
            return this;
        }

        @Override
        public String toString() {
            return status + " " + raw.body();
        }
    }

    public Browser from(String ipAddress) {
        return header("X-Forwarded-For", ipAddress);
    }

    public Browser header(String name, String value) {
        headers.put(name, value);
        return this;
    }

    public Map<String, String> cookies() {
        return cookies;
    }

    public Response get(String path) {
        return send("GET", path, null, null);
    }

    public Response post(String path, Object body) {
        return write("POST", path, body);
    }

    public Response put(String path, Object body) {
        return write("PUT", path, body);
    }

    public Response delete(String path) {
        return write("DELETE", path, null);
    }

    private Response write(String method, String path, Object body) {
        if (!cookies.containsKey("XSRF-TOKEN")) {
            get("/api/v1/auth/session").expect(200);
        }
        return send(method, path, body == null ? null : JSON.writeValueAsString(body), "application/json");
    }

    /** Posts a form without a CSRF token, as an OAuth client's back channel does. */
    public Response form(String path, Map<String, String> fields) {
        return send("POST", path, encode(fields), "application/x-www-form-urlencoded");
    }

    public static String encode(Map<String, String> fields) {
        return fields.entrySet().stream()
                .map(e -> URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8) + "="
                        + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
                .collect(Collectors.joining("&"));
    }

    public Response send(String method, String path, String body, String contentType) {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(baseUrl + path))
                .method(method, body == null ? BodyPublishers.noBody() : BodyPublishers.ofString(body));
        headers.forEach(request::setHeader);
        if (contentType != null) {
            request.setHeader("Content-Type", contentType);
        }
        if (!cookies.isEmpty()) {
            request.setHeader(
                    "Cookie",
                    cookies.entrySet().stream()
                            .map(e -> e.getKey() + "=" + e.getValue())
                            .collect(Collectors.joining("; ")));
        }
        if (cookies.containsKey("XSRF-TOKEN") && "application/json".equals(contentType)) {
            request.setHeader("X-XSRF-TOKEN", cookies.get("XSRF-TOKEN"));
        }
        try {
            HttpResponse<String> response = HTTP.send(request.build(), HttpResponse.BodyHandlers.ofString());
            response.headers().allValues("Set-Cookie").forEach(this::store);
            return new Response(response.statusCode(), response);
        } catch (IOException ex) {
            throw new IllegalStateException(ex);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(ex);
        }
    }

    private void store(String header) {
        String pair = header.split(";", 2)[0];
        String name = pair.substring(0, pair.indexOf('='));
        String value = pair.substring(pair.indexOf('=') + 1);
        if (value.isEmpty() || header.contains("Max-Age=0")) {
            cookies.remove(name);
        } else {
            cookies.put(name, value);
        }
    }
}
