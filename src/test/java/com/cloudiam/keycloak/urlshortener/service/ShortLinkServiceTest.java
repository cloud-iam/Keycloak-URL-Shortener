package com.cloudiam.keycloak.urlshortener.service;

import com.cloudiam.keycloak.urlshortener.storage.InMemoryShortLinkStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("ShortLinkService - storage, resolution, TTL & realm isolation")
class ShortLinkServiceTest {

    private static final long TTL = 900;
    private static final String REALM = "demo";
    private static final String QUERY = "key=example-not-a-real-token&client_id=account";

    private InMemoryShortLinkStore store;
    private ShortLinkService service;

    @BeforeEach
    void setUp() {
        store = new InMemoryShortLinkStore();
        service = new ShortLinkService(store, new ShortCodeGenerator());
    }

    @Test
    @DisplayName("store() returns a 22-character URL-safe code and resolve() gives the query back")
    void roundTrip() {
        String code = service.store(REALM, QUERY, TTL);

        assertThat(code).matches("[A-Za-z0-9_-]{22}");
        assertThat(service.resolve(REALM, code)).contains(QUERY);
    }

    @Test
    @DisplayName("A short link is reusable within its TTL")
    void reusableWithinTtl() {
        String code = service.store(REALM, QUERY, TTL);

        assertThat(service.resolve(REALM, code)).contains(QUERY);
        assertThat(service.resolve(REALM, code)).contains(QUERY);
    }

    @Test
    @DisplayName("TENANT ISOLATION: a code stored for realm A does not resolve in realm B")
    void realmIsolation() {
        String code = service.store("tenantA", QUERY, TTL);

        assertThat(service.resolve("tenantA", code)).contains(QUERY);
        assertThat(service.resolve("tenantB", code)).isEmpty();
    }

    @Test
    @DisplayName("TTL: valid just before expiry, empty just after")
    void expiresAfterTtl() {
        String code = service.store(REALM, QUERY, TTL);

        store.advanceSeconds(TTL - 1);
        assertThat(service.resolve(REALM, code)).contains(QUERY);
        store.advanceSeconds(2);
        assertThat(service.resolve(REALM, code)).isEmpty();
    }

    @Test
    @DisplayName("resolve() rejects malformed codes without touching the store")
    void rejectsMalformedCodes() {
        assertThat(service.resolve(REALM, null)).isEmpty();
        assertThat(service.resolve(REALM, "../../etc/passwd")).isEmpty();
        assertThat(service.resolve(REALM, "short")).isEmpty();
        assertThat(service.resolve(REALM, "abc\r\ndef123")).isEmpty();
    }
}
