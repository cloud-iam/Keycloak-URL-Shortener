package com.cloudiam.keycloak.urlshortener.storage;

import com.cloudiam.keycloak.urlshortener.ShortLinkConstants;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * In-memory, realm-scoped {@link ShortLinkStore} for unit tests, with a controllable clock so TTL
 * expiry can be exercised deterministically.
 */
public class InMemoryShortLinkStore implements ShortLinkStore {

    private static final class Entry {
        final String url;
        final long expiresAtMillis;

        Entry(String url, long expiresAtMillis) {
            this.url = url;
            this.expiresAtMillis = expiresAtMillis;
        }
    }

    private final Map<String, Entry> data = new HashMap<>();
    private long nowMillis = 0L;

    public void advanceSeconds(long seconds) {
        nowMillis += seconds * 1000L;
    }

    public int size() {
        return data.size();
    }

    private static String key(String realm, String code) {
        return realm + ShortLinkConstants.STORE_KEY_REALM_SEPARATOR + code;
    }

    @Override
    public void store(String realm, String code, String url, long ttlSeconds) {
        data.put(key(realm, code), new Entry(url, nowMillis + ttlSeconds * 1000L));
    }

    @Override
    public Optional<String> get(String realm, String code) {
        Entry entry = data.get(key(realm, code));
        if (entry == null || entry.expiresAtMillis <= nowMillis) {
            return Optional.empty();
        }
        return Optional.of(entry.url);
    }
}
