package com.cloudiam.keycloak.urlshortener.storage;

import java.util.Optional;

/**
 * Abstraction over the short-link cache (code to URL). Lets resolution be unit-tested against an
 * in-memory fake. Entries are realm-scoped for tenant isolation.
 */
public interface ShortLinkStore {

    /** Stores the mapping for {@code ttlSeconds}. */
    void store(String realm, String code, String url, long ttlSeconds);

    /** Resolves a code within a realm. */
    Optional<String> get(String realm, String code);
}
