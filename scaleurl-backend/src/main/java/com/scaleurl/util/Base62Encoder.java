package com.scaleurl.util;

import java.util.random.RandomGenerator;

/**
 * Base62 (0-9, A-Z, a-z) encoding helpers. Produces URL-safe identifiers
 * without the ambiguity of padding or punctuation.
 */
public final class Base62Encoder {

    public static final String ALPHABET = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz";
    public static final int BASE = ALPHABET.length();

    private Base62Encoder() {
    }

    /** Encodes a non-negative number. */
    public static String encode(long value) {
        if (value < 0) {
            throw new IllegalArgumentException("value must be non-negative");
        }
        if (value == 0) {
            return "0";
        }
        StringBuilder sb = new StringBuilder();
        long remaining = value;
        while (remaining > 0) {
            sb.append(ALPHABET.charAt((int) (remaining % BASE)));
            remaining /= BASE;
        }
        return sb.reverse().toString();
    }

    /** Decodes a Base62 string produced by {@link #encode(long)}. */
    public static long decode(String encoded) {
        if (encoded == null || encoded.isEmpty()) {
            throw new IllegalArgumentException("encoded value must not be empty");
        }
        long result = 0;
        for (int i = 0; i < encoded.length(); i++) {
            int digit = ALPHABET.indexOf(encoded.charAt(i));
            if (digit < 0) {
                throw new IllegalArgumentException("invalid Base62 character: " + encoded.charAt(i));
            }
            result = Math.addExact(Math.multiplyExact(result, BASE), digit);
        }
        return result;
    }

    /**
     * Returns a uniformly random Base62 string of the given length. With a
     * cryptographically strong generator, codes are unguessable: 7 characters
     * give 62^7 ≈ 3.5 trillion possibilities.
     */
    public static String random(int length, RandomGenerator random) {
        if (length <= 0) {
            throw new IllegalArgumentException("length must be positive");
        }
        char[] chars = new char[length];
        for (int i = 0; i < length; i++) {
            chars[i] = ALPHABET.charAt(random.nextInt(BASE));
        }
        return new String(chars);
    }

    public static boolean isBase62(String value) {
        if (value == null || value.isEmpty()) {
            return false;
        }
        for (int i = 0; i < value.length(); i++) {
            if (ALPHABET.indexOf(value.charAt(i)) < 0) {
                return false;
            }
        }
        return true;
    }
}
