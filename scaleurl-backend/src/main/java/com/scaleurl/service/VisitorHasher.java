package com.scaleurl.service;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.HexFormat;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.stereotype.Component;

import com.scaleurl.config.AppProperties;
import com.scaleurl.repository.SystemSettingsRepository;

/**
 * Produces privacy-preserving visitor identifiers: HMAC-SHA256(secret, ip + user-agent).
 * The IP address itself is never persisted. Without the secret the hash cannot
 * be linked back to an address, and the same visitor maps to the same hash,
 * which is what "unique visitors" are estimated from.
 *
 * <p>This is an estimate: visitors sharing an IP and browser (offices, NAT)
 * collapse into one, and one person on two devices counts twice.
 */
@Component
public class VisitorHasher {

    private final byte[] key;
    /** Mac instances are not thread-safe but are reusable; one per ingest thread. */
    private final ThreadLocal<Mac> mac;

    public VisitorHasher(AppProperties properties, SystemSettingsRepository settings) {
        String secret = properties.analytics().hashSecret();
        if (secret == null || secret.isBlank()) {
            secret = settings.find("analytics.visitor-salt")
                    .orElseThrow(() -> new IllegalStateException("analytics.visitor-salt missing; run migrations"));
        }
        this.key = secret.getBytes(StandardCharsets.UTF_8);
        this.mac = ThreadLocal.withInitial(() -> {
            try {
                Mac m = Mac.getInstance("HmacSHA256");
                m.init(new SecretKeySpec(key, "HmacSHA256"));
                return m;
            } catch (GeneralSecurityException e) {
                throw new IllegalStateException("HmacSHA256 unavailable", e);
            }
        });
    }

    public String hash(String ip, String userAgent) {
        String input = (ip == null ? "" : ip) + "\n" + (userAgent == null ? "" : userAgent);
        // doFinal resets the Mac, so the instance is ready for the next call.
        return HexFormat.of().formatHex(mac.get().doFinal(input.getBytes(StandardCharsets.UTF_8)));
    }
}
