package com.scaleurl.util;

import java.net.IDN;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;

import com.scaleurl.config.AppProperties;
import com.scaleurl.exception.InvalidUrlException;

/**
 * Validates and normalizes destination URLs.
 *
 * <p>Rules:
 * <ul>
 *   <li>Only absolute {@code http} and {@code https} URLs (blocks {@code javascript:}, {@code data:} etc.).</li>
 *   <li>No embedded credentials ({@code https://bank.com@evil.example} phishing trick).</li>
 *   <li>Hostnames must be fully qualified; IDNs are converted to punycode.</li>
 *   <li>Private, loopback and link-local destinations are rejected unless explicitly allowed.</li>
 *   <li>Links to ScaleURL itself are rejected to prevent redirect loops and chains.</li>
 * </ul>
 * No DNS lookups are performed: validation is purely syntactic and fast.
 */
@Component
public class UrlValidator {

    private static final Pattern URL_PARTS = Pattern.compile("^([a-zA-Z][a-zA-Z0-9+.-]*)://([^/?#]*)(.*)$", Pattern.DOTALL);
    private static final Pattern SCHEME_PREFIX = Pattern.compile("^[a-zA-Z][a-zA-Z0-9+.-]*:.*", Pattern.DOTALL);
    private static final Pattern IPV4 = Pattern.compile("^\\d{1,3}(\\.\\d{1,3}){3}$");
    private static final Pattern NUMERIC_LABELS = Pattern.compile("^(0x[0-9a-f]+|\\d+)(\\.(0x[0-9a-f]+|\\d+))*$");
    private static final Pattern HOST_LABEL = Pattern.compile("^(?!-)[a-z0-9-]{1,63}(?<!-)$");
    private static final Pattern TLD = Pattern.compile("^([a-z]{2,63}|xn--[a-z0-9-]{1,59})$");
    /** Characters kept verbatim in path/query/fragment; everything else is percent-encoded. */
    private static final String ALLOWED_TAIL_CHARS =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~:/?#@!$&'()*+,;=%";

    private final int maxLength;
    private final boolean allowPrivateHosts;
    private final List<String> blockedHosts;
    private final String selfHost;
    private final int selfPort;

    public UrlValidator(AppProperties properties) {
        this.maxLength = properties.url().maxLength();
        this.allowPrivateHosts = properties.url().allowPrivateHosts();
        this.blockedHosts = properties.url().blockedHosts() == null ? List.of()
                : properties.url().blockedHosts().stream()
                        .map(String::trim).filter(s -> !s.isEmpty())
                        .map(s -> s.toLowerCase(Locale.ROOT)).toList();
        URI self = URI.create(properties.publicBaseUrl());
        this.selfHost = self.getHost() == null ? "" : self.getHost().toLowerCase(Locale.ROOT);
        this.selfPort = effectivePort(self.getScheme(), self.getPort());
    }

    /**
     * @return the normalized URL (lower-case scheme and host, punycode host,
     *         illegal characters percent-encoded)
     * @throws InvalidUrlException with a user-facing reason
     */
    public String validateAndNormalize(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) {
            throw new InvalidUrlException("A destination URL is required");
        }
        String raw = rawUrl.strip();
        if (raw.length() > maxLength) {
            throw new InvalidUrlException("URLs can be at most " + maxLength + " characters long");
        }
        if (raw.chars().anyMatch(c -> c < 0x20 || c == 0x7F)) {
            throw new InvalidUrlException("The URL contains control characters");
        }

        Matcher matcher = URL_PARTS.matcher(raw);
        if (!matcher.matches()) {
            if (SCHEME_PREFIX.matcher(raw).matches()) {
                throw new InvalidUrlException("Only http:// and https:// URLs are supported");
            }
            throw new InvalidUrlException("The URL must start with http:// or https://");
        }
        String scheme = matcher.group(1).toLowerCase(Locale.ROOT);
        if (!scheme.equals("http") && !scheme.equals("https")) {
            throw new InvalidUrlException("Only http:// and https:// URLs are supported");
        }

        String authority = matcher.group(2);
        if (authority.contains("@")) {
            throw new InvalidUrlException("URLs containing credentials (user:password@) are not allowed");
        }
        HostPort hostPort = splitHostPort(authority);
        String host = normalizeHost(hostPort.host());
        validateHost(host);

        String tail = percentEncodeIllegal(matcher.group(3));
        String normalized = scheme + "://" + host + (hostPort.port() == null ? "" : ":" + hostPort.port()) + tail;

        URI uri;
        try {
            uri = new URI(normalized);
        } catch (URISyntaxException e) {
            throw new InvalidUrlException("The URL is malformed");
        }
        if (uri.getHost() == null) {
            throw new InvalidUrlException("The URL must include a valid host name");
        }
        if (isSelf(host, effectivePort(scheme, uri.getPort()))) {
            throw new InvalidUrlException("Links to ScaleURL itself cannot be shortened");
        }
        if (normalized.length() > maxLength) {
            throw new InvalidUrlException("URLs can be at most " + maxLength + " characters long");
        }
        return normalized;
    }

    private record HostPort(String host, Integer port) {
    }

    private HostPort splitHostPort(String authority) {
        if (authority.isEmpty()) {
            throw new InvalidUrlException("The URL must include a host name");
        }
        String host = authority;
        String portPart = null;
        if (authority.startsWith("[")) {
            int end = authority.indexOf(']');
            if (end < 0) {
                throw new InvalidUrlException("The URL has an invalid IPv6 address");
            }
            host = authority.substring(0, end + 1);
            String rest = authority.substring(end + 1);
            if (!rest.isEmpty()) {
                if (!rest.startsWith(":")) {
                    throw new InvalidUrlException("The URL has an invalid port");
                }
                portPart = rest.substring(1);
            }
        } else {
            int colon = authority.lastIndexOf(':');
            if (colon >= 0) {
                host = authority.substring(0, colon);
                portPart = authority.substring(colon + 1);
            }
        }
        Integer port = null;
        if (portPart != null && !portPart.isEmpty()) {
            try {
                port = Integer.parseInt(portPart);
            } catch (NumberFormatException e) {
                throw new InvalidUrlException("The URL has an invalid port");
            }
            if (port < 1 || port > 65535) {
                throw new InvalidUrlException("The URL has an invalid port");
            }
        }
        if (host.isEmpty()) {
            throw new InvalidUrlException("The URL must include a host name");
        }
        return new HostPort(host, port);
    }

    private String normalizeHost(String host) {
        if (host.startsWith("[")) {
            return host.toLowerCase(Locale.ROOT);
        }
        String trimmed = host.endsWith(".") ? host.substring(0, host.length() - 1) : host;
        try {
            return IDN.toASCII(trimmed, IDN.USE_STD3_ASCII_RULES).toLowerCase(Locale.ROOT);
        } catch (IllegalArgumentException e) {
            throw new InvalidUrlException("The URL has an invalid host name");
        }
    }

    private void validateHost(String host) {
        if (host.startsWith("[")) {
            InetAddress address = parseLiteral(host.substring(1, host.length() - 1));
            if (!(address instanceof Inet6Address)) {
                throw new InvalidUrlException("The URL has an invalid IPv6 address");
            }
            checkAddress(address);
            return;
        }
        if (IPV4.matcher(host).matches()) {
            for (String octet : host.split("\\.")) {
                if (Integer.parseInt(octet) > 255) {
                    throw new InvalidUrlException("The URL has an invalid IP address");
                }
            }
            checkAddress(parseLiteral(host));
            return;
        }
        if (NUMERIC_LABELS.matcher(host).matches()) {
            // e.g. http://2130706433 or http://0x7f.1 — obfuscated IP forms
            throw new InvalidUrlException("Unsupported IP address format");
        }

        String[] labels = host.split("\\.", -1);
        for (String label : labels) {
            if (!HOST_LABEL.matcher(label).matches()) {
                throw new InvalidUrlException("The URL has an invalid host name");
            }
        }
        if (!allowPrivateHosts) {
            if (host.equals("localhost") || host.endsWith(".localhost") || host.endsWith(".local")
                    || host.endsWith(".internal") || host.endsWith(".lan") || host.endsWith(".home.arpa")) {
                throw new InvalidUrlException("Links to local or private network hosts are not allowed");
            }
            if (labels.length < 2 || !TLD.matcher(labels[labels.length - 1]).matches()) {
                throw new InvalidUrlException("The URL must use a fully qualified domain name");
            }
        }
        for (String blocked : blockedHosts) {
            if (host.equals(blocked) || host.endsWith("." + blocked)) {
                throw new InvalidUrlException("Links to this domain are not allowed");
            }
        }
    }

    private void checkAddress(InetAddress address) {
        if (allowPrivateHosts) {
            return;
        }
        boolean privateRange = address.isLoopbackAddress() || address.isSiteLocalAddress()
                || address.isLinkLocalAddress() || address.isAnyLocalAddress() || address.isMulticastAddress();
        byte[] bytes = address.getAddress();
        if (address instanceof Inet4Address) {
            int first = bytes[0] & 0xFF;
            int second = bytes[1] & 0xFF;
            // 0.0.0.0/8, 100.64.0.0/10 (CGNAT), 198.18.0.0/15 (benchmarking), 240.0.0.0/4 (reserved)
            privateRange |= first == 0 || (first == 100 && second >= 64 && second <= 127)
                    || (first == 198 && (second == 18 || second == 19)) || first >= 240;
        } else if ((bytes[0] & 0xFE) == 0xFC) {
            privateRange = true; // fc00::/7 unique local
        }
        if (privateRange) {
            throw new InvalidUrlException("Links to local or private network addresses are not allowed");
        }
    }

    private static InetAddress parseLiteral(String literal) {
        try {
            // Safe: getByName does not perform DNS resolution for IP literals.
            return InetAddress.getByName(literal);
        } catch (UnknownHostException e) {
            throw new InvalidUrlException("The URL has an invalid IP address");
        }
    }

    private boolean isSelf(String host, int port) {
        return !selfHost.isEmpty() && host.equals(selfHost) && port == selfPort;
    }

    private static int effectivePort(String scheme, int port) {
        if (port > 0) {
            return port;
        }
        return "https".equalsIgnoreCase(scheme) ? 443 : 80;
    }

    /** Percent-encodes characters (spaces, non-ASCII, quotes...) that are illegal in a URI. */
    static String percentEncodeIllegal(String value) {
        StringBuilder sb = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); ) {
            int cp = value.codePointAt(i);
            int len = Character.charCount(cp);
            if (cp < 128 && ALLOWED_TAIL_CHARS.indexOf(cp) >= 0) {
                if (cp == '%' && !isPercentEscape(value, i)) {
                    sb.append("%25");
                } else {
                    sb.append((char) cp);
                }
            } else {
                for (byte b : new String(Character.toChars(cp)).getBytes(StandardCharsets.UTF_8)) {
                    sb.append('%').append(String.format("%02X", b & 0xFF));
                }
            }
            i += len;
        }
        return sb.toString();
    }

    private static boolean isPercentEscape(String value, int index) {
        return index + 2 < value.length()
                && Character.digit(value.charAt(index + 1), 16) >= 0
                && Character.digit(value.charAt(index + 2), 16) >= 0;
    }
}
