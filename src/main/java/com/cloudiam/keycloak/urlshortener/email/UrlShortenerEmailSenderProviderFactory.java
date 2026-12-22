package com.cloudiam.keycloak.urlshortener.email;

import com.cloudiam.keycloak.urlshortener.ShortLinkConstants;
import com.cloudiam.keycloak.urlshortener.service.ShortCodeGenerator;
import com.cloudiam.keycloak.urlshortener.service.ShortLinkService;
import com.cloudiam.keycloak.urlshortener.storage.ShortLinkStore;
import com.cloudiam.keycloak.urlshortener.storage.SingleUseObjectShortLinkStore;
import org.jboss.logging.Logger;
import org.keycloak.Config;
import org.keycloak.email.EmailSenderProvider;
import org.keycloak.email.EmailSenderProviderFactory;
import org.keycloak.models.KeycloakSession;
import org.keycloak.models.KeycloakSessionFactory;

/**
 * Factory for {@link UrlShortenerEmailSenderProvider}. Activate via
 * {@code --spi-email-sender--provider-default=cloudiam-url-shortener} (NOT {@code ...--provider}, which
 * makes Keycloak drop the built-in {@code default} sender this provider delegates to).
 */
public class UrlShortenerEmailSenderProviderFactory implements EmailSenderProviderFactory {

    private static final Logger LOGGER = Logger.getLogger(UrlShortenerEmailSenderProviderFactory.class);

    private ShortCodeGenerator codeGenerator;

    @Override
    public EmailSenderProvider create(KeycloakSession session) {
        ShortLinkStore store = new SingleUseObjectShortLinkStore(session);
        ShortLinkService service = new ShortLinkService(store, codeGenerator);
        return new UrlShortenerEmailSenderProvider(session, service);
    }

    @Override
    public void init(Config.Scope config) {
        this.codeGenerator = new ShortCodeGenerator();
        LOGGER.info("URL shortener email sender initialised");
    }

    @Override
    public void postInit(KeycloakSessionFactory factory) {
        // nothing to do
    }

    @Override
    public void close() {
        // nothing to close
    }

    @Override
    public String getId() {
        return ShortLinkConstants.PROVIDER_ID;
    }
}
