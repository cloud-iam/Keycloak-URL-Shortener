package com.cloudiam.keycloak.urlshortener;

/** Default configuration constants; most are overridable via Keycloak SPI config. */
public final class ShortLinkConstants {

    private ShortLinkConstants() {
    }

    /** Provider id used by Keycloak to select this email sender. */
    public static final String PROVIDER_ID = "cloudiam-url-shortener";

    /** Random bytes per code: 16 = 128 bits of entropy (22 URL-safe Base64 chars), unguessable. */
    public static final int CODE_BYTES = 16;

    /** Path segment for short links ({@code /realms/{realm}/s/{code}}); must match the resource factory id. */
    public static final String PATH_SEGMENT = "s";

    /** Store-key prefix, to avoid collisions in the single-use object store. */
    public static final String STORE_KEY_PREFIX = "ciam-shorturl.";

    /** Realm/code separator; keys are realm-scoped ({@code ciam-shorturl.{realm}:{code}}) for tenant isolation. */
    public static final String STORE_KEY_REALM_SEPARATOR = ":";

    /** Note key under which the original URL is stored. */
    public static final String STORE_URL_NOTE = "u";

    /**
     * i18n message key for the themed error page shown when a short link is unknown or expired.
     * Resolved against the realm theme's message bundle; the localized text lives in
     * {@code theme-resources/messages/messages_{en,fr}.properties}. A constant (never the requested
     * code) is passed to the form provider, so the user-supplied code can never be reflected.
     */
    public static final String ERROR_MESSAGE_KEY = "shortLinkInvalidOrExpired";

    /** Longest action-link query shortened; Keycloak's are 1-2 KB. */
    public static final int MAX_QUERY_LENGTH = 4096;
}
