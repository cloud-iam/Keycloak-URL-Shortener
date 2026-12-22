package com.cloudiam.keycloak.urlshortener.service;

import com.cloudiam.keycloak.urlshortener.storage.ShortLinkStore;
import org.jboss.logging.Logger;

import java.util.Optional;

/**
 * Stores the query of a realm's action-token link under a short code, and resolves it back. Only the query is
 * stored: the redirect always goes to the realm's own action-token endpoint, so a short link cannot point elsewhere.
 */
public class ShortLinkService {

    private static final Logger LOGGER = Logger.getLogger(ShortLinkService.class);

    private final ShortLinkStore store;
    private final ShortCodeGenerator codeGenerator;

    public ShortLinkService(ShortLinkStore store, ShortCodeGenerator codeGenerator) {
        this.store = store;
        this.codeGenerator = codeGenerator;
    }

    /** Stores {@code query} for {@code ttlSeconds} under a fresh code (128 random bits: no collision to handle). */
    public String store(String realmName, String query, long ttlSeconds) {
        String code = codeGenerator.generate();
        store.store(realmName, code, query, ttlSeconds);
        LOGGER.debugf("Short link created (realm=%s, ttl=%ds)", realmName, ttlSeconds);
        return code;
    }

    /** The action-token query stored under {@code code} in this realm. */
    public Optional<String> resolve(String realmName, String code) {
        if (!ShortCodeGenerator.isValidCodeFormat(code)) {
            return Optional.empty();
        }
        return store.get(realmName, code);
    }
}
