package com.iam.authentication;

import com.iam.common.config.IamProperties;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;
import org.springframework.web.util.WebUtils;

/** Ties an unfinished sign-in to the browser that started it. */
@Component
class AttemptCookie {

    private static final Duration LIFETIME = Duration.ofMinutes(5);

    private final String name;
    private final boolean secure;

    AttemptCookie(IamProperties properties) {
        this.secure = properties.cookies().secure();
        this.name = secure ? "__Secure-iam_login" : "iam_login";
    }

    String read(HttpServletRequest request) {
        Cookie cookie = WebUtils.getCookie(request, name);
        return cookie == null ? null : cookie.getValue();
    }

    void write(HttpServletResponse response, String token) {
        add(response, token, LIFETIME);
    }

    void clear(HttpServletResponse response) {
        add(response, "", Duration.ZERO);
    }

    private void add(HttpServletResponse response, String value, Duration maxAge) {
        response.addHeader(
                HttpHeaders.SET_COOKIE,
                ResponseCookie.from(name, value)
                        .httpOnly(true)
                        .secure(secure)
                        .sameSite("Strict")
                        .path("/api/v1/auth")
                        .maxAge(maxAge)
                        .build()
                        .toString());
    }
}
