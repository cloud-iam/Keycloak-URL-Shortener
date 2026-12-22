package com.cloudiam.keycloak.urlshortener.storage;

import com.cloudiam.keycloak.urlshortener.ShortLinkConstants;
import org.keycloak.models.KeycloakSession;
import org.keycloak.models.SingleUseObjectProvider;

import java.util.Map;
import java.util.Optional;

/**
 * {@link ShortLinkStore} backed by Keycloak's Infinispan {@link SingleUseObjectProvider} (cluster
 * replication + native TTL). Keys are prefixed and realm-scoped to avoid clashing with action tokens.
 */
public class SingleUseObjectShortLinkStore implements ShortLinkStore {

    private final KeycloakSession session;

    public SingleUseObjectShortLinkStore(KeycloakSession session) {
        this.session = session;
    }

    private SingleUseObjectProvider singleUseProvider() {
        return session.singleUseObjects();
    }

    private static String key(String realm, String code) {
        return ShortLinkConstants.STORE_KEY_PREFIX
                + realm
                + ShortLinkConstants.STORE_KEY_REALM_SEPARATOR
                + code;
    }

    @Override
    public void store(String realm, String code, String url, long ttlSeconds) {
        // put, not putIfAbsent + replace: replace drops the lifespan, and the entry would never expire
        singleUseProvider().put(key(realm, code), ttlSeconds, Map.of(ShortLinkConstants.STORE_URL_NOTE, url));
    }

    @Override
    public Optional<String> get(String realm, String code) {
        return Optional.ofNullable(singleUseProvider().get(key(realm, code)))
                .map(notes -> notes.get(ShortLinkConstants.STORE_URL_NOTE));
    }
}
