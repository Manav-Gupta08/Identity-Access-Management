package com.iam.session;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Best-effort names for display in a session list. User agents are self-reported and trivially forged, so nothing
 * here feeds a security decision.
 */
final class UserAgentParser {

    /** Order matters: most browsers also claim to be Chrome or Safari. */
    private static final Map<String, String> BROWSERS = new LinkedHashMap<>();

    private static final Map<String, String> SYSTEMS = new LinkedHashMap<>();

    static {
        BROWSERS.put("Edg", "Edge");
        BROWSERS.put("OPR/", "Opera");
        BROWSERS.put("Firefox/", "Firefox");
        BROWSERS.put("FxiOS/", "Firefox");
        BROWSERS.put("CriOS/", "Chrome");
        BROWSERS.put("Chrome/", "Chrome");
        BROWSERS.put("Safari/", "Safari");
        BROWSERS.put("curl/", "curl");

        SYSTEMS.put("iPhone", "iOS");
        SYSTEMS.put("iPad", "iPadOS");
        SYSTEMS.put("Android", "Android");
        SYSTEMS.put("Windows", "Windows");
        SYSTEMS.put("Mac OS X", "macOS");
        SYSTEMS.put("CrOS", "ChromeOS");
        SYSTEMS.put("Linux", "Linux");
    }

    private UserAgentParser() {}

    static String browser(String userAgent) {
        return match(BROWSERS, userAgent);
    }

    static String operatingSystem(String userAgent) {
        return match(SYSTEMS, userAgent);
    }

    private static String match(Map<String, String> markers, String userAgent) {
        if (userAgent == null) {
            return null;
        }
        return markers.entrySet().stream()
                .filter(entry -> userAgent.contains(entry.getKey()))
                .map(Map.Entry::getValue)
                .findFirst()
                .orElse(null);
    }
}
