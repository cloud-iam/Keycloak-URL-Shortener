package com.cloudiam.keycloak.urlshortener.rest;

import com.cloudiam.keycloak.urlshortener.ShortLinkConstants;
import org.keycloak.Config;
import org.keycloak.models.KeycloakSession;
import org.keycloak.models.KeycloakSessionFactory;
import org.keycloak.services.resource.RealmResourceProvider;
import org.keycloak.services.resource.RealmResourceProviderFactory;

/**
 * Registers the redirect endpoint at {@code /realms/{realm}/s}. The factory id must equal
 * {@link ShortLinkConstants#PATH_SEGMENT} (Keycloak derives the URL path from the id).
 */
public class ShortLinkResourceProviderFactory implements RealmResourceProviderFactory {

    @Override
    public String getId() {
        return ShortLinkConstants.PATH_SEGMENT;
    }

    @Override
    public RealmResourceProvider create(KeycloakSession session) {
        return new ShortLinkResourceProvider(session);
    }

    @Override
    public void init(Config.Scope config) {
        // nothing to configure
    }

    @Override
    public void postInit(KeycloakSessionFactory factory) {
        // nothing to do
    }

    @Override
    public void close() {
        // nothing to close
    }
}
