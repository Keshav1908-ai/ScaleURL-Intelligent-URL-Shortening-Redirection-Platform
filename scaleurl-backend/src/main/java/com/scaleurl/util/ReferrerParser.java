package com.scaleurl.util;

import java.net.URI;
import java.util.Locale;

/**
 * Reduces a Referer header to its host ("news.ycombinator.com"). Full
 * referring URLs can contain personal data (search terms, session ids), so
 * they are never stored.
 */
public final class ReferrerParser {

    private static final int MAX_LENGTH = 253;

    private ReferrerParser() {
    }

    /**
     * @param referer  raw Referer header, may be null
     * @param selfHost host of this service; self-referrals are treated as direct traffic
     * @return the referring host without a leading "www.", or null for direct traffic
     */
    public static String toHost(String referer, String selfHost) {
        if (referer == null || referer.isBlank()) {
            return null;
        }
        try {
            URI uri = URI.create(referer.strip());
            String host = uri.getHost();
            if (host == null || host.isBlank()) {
                return null;
            }
            host = host.toLowerCase(Locale.ROOT);
            if (host.startsWith("www.")) {
                host = host.substring(4);
            }
            if (selfHost != null && host.equalsIgnoreCase(selfHost)) {
                return null;
            }
            return host.length() > MAX_LENGTH ? host.substring(0, MAX_LENGTH) : host;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
