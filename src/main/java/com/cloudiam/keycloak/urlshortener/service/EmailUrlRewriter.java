package com.cloudiam.keycloak.urlshortener.service;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * Detects http(s) URLs in an email body and replaces them via a caller-supplied {@code registrar}
 * function. Pure (no Keycloak runtime), so detection/replacement is fully unit-testable.
 */
public final class EmailUrlRewriter {

    private EmailUrlRewriter() {
        // utility class
    }

    /** Matches absolute http(s) URLs, stopping at whitespace and common HTML/text delimiters. */
    private static final Pattern URL_PATTERN =
            Pattern.compile("https?://[^\\s\"'<>`\\\\)\\]}]+", Pattern.CASE_INSENSITIVE);

    /** Trailing sentence punctuation (a run at the end of a match) that is unlikely to be part of the URL. */
    private static final Pattern TRAILING_PUNCTUATION = Pattern.compile("[.,;:!?]+$");

    /** Rewrites every shortenable URL in {@code body} via {@code registrar}; returns {@code body} unchanged if nothing matched. */
    public static String rewrite(String body, Function<String, String> registrar) {
        if (body == null || body.isEmpty()) {
            return body;
        }
        // replaceAll uses the function result verbatim (no group/backref expansion). The cache
        // registers each distinct URL at most once; trailing punctuation is preserved verbatim.
        Map<String, String> cache = new HashMap<>();
        return URL_PATTERN.matcher(body).replaceAll(match -> {
            String raw = match.group();
            String url = trimTrailingPunctuation(raw);
            String tail = raw.substring(url.length());
            String replacement = cache.computeIfAbsent(url, registrar);
            return (replacement != null ? replacement : url) + tail;
        });
    }

    /** Strips trailing sentence punctuation ({@code .,;:!?}) unlikely to be part of the URL. */
    static String trimTrailingPunctuation(String url) {
        return TRAILING_PUNCTUATION.matcher(url).replaceAll("");
    }
}
