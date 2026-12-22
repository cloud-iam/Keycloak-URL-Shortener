package com.cloudiam.keycloak.urlshortener.service;

import com.cloudiam.keycloak.urlshortener.ShortLinkConstants;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.regex.Pattern;

/**
 * Generates and validates short codes. Codes come from {@link SecureRandom}, URL-safe Base64, no
 * padding (16 bytes = 128 bits of entropy, 22 chars), so the sensitive links they stand in for
 * cannot be enumerated.
 */
public final class ShortCodeGenerator {

    private static final Pattern CODE_PATTERN = Pattern.compile("^[A-Za-z0-9_-]{8,128}$");

    private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();

    private final SecureRandom secureRandom;
    private final int numBytes;

    public ShortCodeGenerator() {
        this(new SecureRandom(), ShortLinkConstants.CODE_BYTES);
    }

    public ShortCodeGenerator(SecureRandom secureRandom, int numBytes) {
        if (numBytes < 8) {
            throw new IllegalArgumentException("numBytes must be >= 8 to keep codes unguessable");
        }
        this.secureRandom = secureRandom;
        this.numBytes = numBytes;
    }

    /** A fresh, URL-safe, unpredictable code. */
    public String generate() {
        byte[] buffer = new byte[numBytes];
        secureRandom.nextBytes(buffer);
        return ENCODER.encodeToString(buffer);
    }

    /** Strict format check (URL-safe Base64, bounded length): rejects traversal/CRLF/query/payloads. */
    public static boolean isValidCodeFormat(String code) {
        return code != null && CODE_PATTERN.matcher(code).matches();
    }
}
