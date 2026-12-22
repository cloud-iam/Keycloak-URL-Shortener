package com.cloudiam.keycloak.urlshortener.rest;

import com.cloudiam.keycloak.urlshortener.service.ActionLinks;
import com.cloudiam.keycloak.urlshortener.service.ShortCodeGenerator;
import com.cloudiam.keycloak.urlshortener.service.ShortLinkService;
import com.cloudiam.keycloak.urlshortener.storage.ShortLinkStore;
import com.cloudiam.keycloak.urlshortener.storage.SingleUseObjectShortLinkStore;
import org.keycloak.models.KeycloakSession;
import org.keycloak.models.RealmModel;
import org.keycloak.services.resource.RealmResourceProvider;

/**
 * Exposes the short-link redirect endpoint at {@code /realms/{realm}/s/*}.
 */
public class ShortLinkResourceProvider implements RealmResourceProvider {

    private final KeycloakSession session;

    public ShortLinkResourceProvider(KeycloakSession session) {
        this.session = session;
    }

    @Override
    public Object getResource() {
        // Mounted under /realms/{realm}/, so the context realm is guaranteed present here. Resolve it
        // first (fail fast) before doing any setup work.
        RealmModel realm = session.getContext().getRealm();
        ShortLinkStore store = new SingleUseObjectShortLinkStore(session);
        // The generator is unused on the resolution path, but ShortLinkService requires one.
        ShortLinkService service = new ShortLinkService(store, new ShortCodeGenerator());
        String prefix = ActionLinks.prefix(session.getContext().getUri(), realm.getName());
        return new ShortLinkResource(session, service, realm.getName(), prefix);
    }

    @Override
    public void close() {
        // nothing to close
    }
}
