package com.scaleurl.util;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Lightweight, dependency-free User-Agent classifier. It deliberately keeps
 * only coarse categories (device class, browser family, OS family), which is
 * all the analytics need and avoids storing fingerprint-grade detail.
 */
public final class UserAgentParser {

    public record ParsedUserAgent(String deviceType, String browser, String operatingSystem) {
    }

    public static final String DESKTOP = "Desktop";
    public static final String MOBILE = "Mobile";
    public static final String TABLET = "Tablet";
    public static final String BOT = "Bot";
    public static final String UNKNOWN = "Unknown";

    private static final Pattern BOT_PATTERN = Pattern.compile(
            "bot|crawler|spider|crawling|slurp|facebookexternalhit|embedly|preview|curl/|wget/|python-requests"
                    + "|python-urllib|go-http-client|java/|okhttp|httpclient|axios/|node-fetch|headlesschrome"
                    + "|lighthouse|pingdom|uptime|monitor");
    private static final Pattern TABLET_PATTERN = Pattern.compile("ipad|tablet|kindle|silk/|playbook|nexus (7|9|10)");
    private static final Pattern MOBILE_PATTERN = Pattern.compile(
            "mobi|iphone|ipod|windows phone|opera mini|blackberry|bb10|android.*mobile");

    private UserAgentParser() {
    }

    public static ParsedUserAgent parse(String userAgent) {
        if (userAgent == null || userAgent.isBlank()) {
            return new ParsedUserAgent(UNKNOWN, UNKNOWN, UNKNOWN);
        }
        String ua = userAgent.toLowerCase(Locale.ROOT);
        return new ParsedUserAgent(deviceType(ua), browser(ua), operatingSystem(ua));
    }

    private static String deviceType(String ua) {
        if (BOT_PATTERN.matcher(ua).find()) {
            return BOT;
        }
        if (TABLET_PATTERN.matcher(ua).find() || (ua.contains("android") && !ua.contains("mobile"))) {
            return TABLET;
        }
        if (MOBILE_PATTERN.matcher(ua).find()) {
            return MOBILE;
        }
        if (ua.contains("windows nt") || ua.contains("macintosh") || ua.contains("x11") || ua.contains("cros")
                || ua.contains("linux")) {
            return DESKTOP;
        }
        return UNKNOWN;
    }

    private static String browser(String ua) {
        if (ua.contains("edg/") || ua.contains("edge/") || ua.contains("edga/") || ua.contains("edgios/")) {
            return "Edge";
        }
        if (ua.contains("opr/") || ua.contains("opera")) {
            return "Opera";
        }
        if (ua.contains("samsungbrowser/")) {
            return "Samsung Internet";
        }
        if (ua.contains("firefox/") || ua.contains("fxios/")) {
            return "Firefox";
        }
        if (ua.contains("chrome/") || ua.contains("crios/") || ua.contains("chromium/")) {
            return "Chrome";
        }
        if (ua.contains("safari/") && (ua.contains("version/") || ua.contains("mobile/"))) {
            return "Safari";
        }
        if (ua.contains("msie") || ua.contains("trident/")) {
            return "Internet Explorer";
        }
        if (BOT_PATTERN.matcher(ua).find()) {
            return "Bot";
        }
        return "Other";
    }

    private static String operatingSystem(String ua) {
        if (ua.contains("windows")) {
            return "Windows";
        }
        if (ua.contains("iphone") || ua.contains("ipad") || ua.contains("ipod")) {
            return "iOS";
        }
        if (ua.contains("android")) {
            return "Android";
        }
        if (ua.contains("cros")) {
            return "ChromeOS";
        }
        if (ua.contains("mac os x") || ua.contains("macintosh")) {
            return "macOS";
        }
        if (ua.contains("linux") || ua.contains("x11")) {
            return "Linux";
        }
        return UNKNOWN;
    }
}
