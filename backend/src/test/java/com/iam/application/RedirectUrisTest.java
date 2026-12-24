package com.iam.application;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class RedirectUrisTest {

    @ParameterizedTest
    @CsvSource({
        "https://app.example.test/callback, WEB",
        "https://app.example.test/callback?tenant=1, WEB",
        "http://localhost:3000/callback, SPA",
        "http://127.0.0.1/callback, NATIVE",
        "http://[::1]:8000/callback, NATIVE",
        "com.example.app:/callback, NATIVE"
    })
    void acceptsExactAddresses(String uri, Application.Type type) {
        assertThat(RedirectUris.problemWith(uri, type)).isNull();
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "/callback",
                "http://app.example.test/callback",
                "http://localhost.evil.test/callback",
                "https://app.example.test/callback#fragment",
                "https://user:pass@app.example.test/callback",
                "https://*.example.test/callback",
                "https:///callback",
                "javascript:alert(1)",
                "data:text/html,x",
                "com.example.app:/callback",
                "not a uri"
            })
    void rejectsAnythingAmbiguousForWebApplications(String uri) {
        assertThat(RedirectUris.problemWith(uri, Application.Type.WEB)).isNotNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"myapp:/callback", "javascript:alert(1)"})
    void nativeSchemesMustBeReversedDomains(String uri) {
        assertThat(RedirectUris.problemWith(uri, Application.Type.NATIVE)).isNotNull();
    }
}
