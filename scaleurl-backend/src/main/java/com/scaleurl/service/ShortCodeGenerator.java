package com.scaleurl.service;

import java.security.SecureRandom;

import org.springframework.stereotype.Component;

import com.scaleurl.util.Base62Encoder;

/**
 * Generates random Base62 short codes from a CSPRNG. Codes are unguessable
 * (unlike encoding a sequential id, which would let anyone enumerate every
 * link), and uniqueness is guaranteed by the database constraint plus retry.
 */
@Component
public class ShortCodeGenerator {

    private final SecureRandom random = new SecureRandom();

    public String generate(int length) {
        return Base62Encoder.random(length, random);
    }
}
