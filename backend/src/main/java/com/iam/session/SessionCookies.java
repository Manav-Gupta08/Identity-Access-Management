package com.iam.session;

import com.iam.common.config.IamProperties;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Clock;
import java.time.Duration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;
import org.springframework.web.util.WebUtils;

/**
 * Reads and writes the session cookie. It is HttpOnly and, in production, uses the {@code __Host-} prefix so no other
 * host can set it. SameSite is Lax because applications send people here through top-level navigation.
 */
@Component
public class SessionCookies {

    private final String name;
    private final boolean secure;
    private final Clock clock;

    public SessionCookies(IamProperties properties, Clock clock) {
        this.secure = properties.cookies().secure();
        this.name = secure ? "__Host-iam_session" : "iam_session";
        this.clock = clock;
    }

    public String read(HttpServletRequest request) {
        Cookie cookie = WebUtils.getCookie(request, name);
        return cookie == null ? null : cookie.getValue();
    }

    public void write(HttpServletResponse response, IssuedSession session) {
        add(response, session.token(), Duration.between(clock.instant(), session.expiresAt()));
    }

    public void clear(HttpServletResponse response) {
        add(response, "", Duration.ZERO);
    }

    private void add(HttpServletResponse response, String value, Duration maxAge) {
        response.addHeader(
                HttpHeaders.SET_COOKIE,
                ResponseCookie.from(name, value)
                        .httpOnly(true)
                        .secure(secure)
                        .sameSite("Lax")
                        .path("/")
                        .maxAge(maxAge)
                        .build()
                        .toString());
    }
}
