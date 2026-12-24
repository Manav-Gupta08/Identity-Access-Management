package com.iam.application;

import com.iam.common.error.ApiException;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Decides which redirect addresses may be registered. At sign-in the authorization server compares the requested
 * address with the registered ones exactly, so nothing here needs to support patterns.
 */
final class RedirectUris {

    private static final Set<String> LOOPBACK = Set.of("localhost", "127.0.0.1", "[::1]");

    private RedirectUris() {}

    static void check(String field, List<String> uris, Application.Type type) {
        for (String uri : uris) {
            String problem = problemWith(uri, type);
            if (problem != null) {
                throw ApiException.invalid(field, "'" + uri + "' " + problem);
            }
        }
    }

    static String problemWith(String value, Application.Type type) {
        URI uri;
        try {
            uri = new URI(value);
        } catch (URISyntaxException ex) {
            return "is not a valid address";
        }
        if (!uri.isAbsolute()) {
            return "must be absolute";
        }
        if (uri.getRawFragment() != null) {
            return "must not contain a fragment";
        }
        if (value.contains("*")) {
            return "must not contain wildcards";
        }
        String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
        if (scheme.equals("https") || scheme.equals("http")) {
            if (uri.getHost() == null || uri.getRawUserInfo() != null) {
                return "must name a host and carry no credentials";
            }
            if (scheme.equals("http") && !LOOPBACK.contains(uri.getHost().toLowerCase(Locale.ROOT))) {
                return "must use https, except on localhost";
            }
            return null;
        }
        // RFC 8252: private-use schemes are for installed apps and should be a reversed domain name.
        if (type != Application.Type.NATIVE) {
            return "must use https";
        }
        return scheme.contains(".") ? null : "must use a reverse-domain scheme such as com.example.app:/callback";
    }
}
