package com.cloudiam.keycloak.urlshortener.email;

import com.cloudiam.keycloak.urlshortener.ShortLinkConstants;
import com.cloudiam.keycloak.urlshortener.service.ActionLinks;
import com.cloudiam.keycloak.urlshortener.service.EmailUrlRewriter;
import com.cloudiam.keycloak.urlshortener.service.ShortLinkService;
import org.jboss.logging.Logger;
import org.keycloak.common.util.Time;
import org.keycloak.email.EmailException;
import org.keycloak.email.EmailSenderProvider;
import org.keycloak.models.KeycloakSession;
import org.keycloak.models.KeycloakUriInfo;
import org.keycloak.models.RealmModel;

import java.util.HashMap;
import java.util.Map;
import java.util.OptionalLong;
import java.util.function.Function;

/**
 * {@link EmailSenderProvider} that replaces the realm's action-token links in every outgoing email by short links,
 * then delegates the SMTP send to Keycloak's built-in {@code default} sender. Other links are left untouched.
 */
public class UrlShortenerEmailSenderProvider implements EmailSenderProvider {

    private static final Logger LOGGER = Logger.getLogger(UrlShortenerEmailSenderProvider.class);

    private final KeycloakSession session;
    private final ShortLinkService service;

    public UrlShortenerEmailSenderProvider(KeycloakSession session, ShortLinkService service) {
        this.session = session;
        this.service = service;
    }

    @Override
    public void send(Map<String, String> config, String address, String subject, String textBody, String htmlBody)
            throws EmailException {
        String rewrittenText = textBody;
        String rewrittenHtml = htmlBody;
        try {
            RealmModel realm = session.getContext().getRealm();
            if (realm != null) {
                KeycloakUriInfo uri = session.getContext().getUri();
                String prefix = ActionLinks.prefix(uri, realm.getName());
                // Shared cache so the same URL gets the same short link across the text and HTML parts.
                Map<String, String> cache = new HashMap<>();
                // Unescaped first: an HTML body's link may be HTML-escaped
                Function<String, String> registrar = url -> cache.computeIfAbsent(url.replace("&amp;", "&"),
                        u -> shorten(u, prefix, uri, realm.getName()));
                rewrittenText = EmailUrlRewriter.rewrite(textBody, registrar);
                rewrittenHtml = EmailUrlRewriter.rewrite(htmlBody, registrar);
            }
        } catch (RuntimeException e) {
            // Never let shortening break email delivery: fall back to the original bodies.
            LOGGER.warnf(e, "URL shortening failed; sending email with original URLs");
            rewrittenText = textBody;
            rewrittenHtml = htmlBody;
        }
        delegate().send(config, address, subject, rewrittenText, rewrittenHtml);
    }

    @Override
    public void validate(Map<String, String> config) throws EmailException {
        delegate().validate(config);
    }

    /** The short link replacing {@code url}, or {@code null} to leave it as is. */
    private String shorten(String url, String prefix, KeycloakUriInfo uri, String realmName) {
        if (!url.startsWith(prefix)) {
            return null;
        }
        String query = url.substring(prefix.length());
        if (query.length() > ShortLinkConstants.MAX_QUERY_LENGTH) {
            return null;
        }
        OptionalLong expiration = ActionLinks.expiration(session, query);
        long ttlSeconds = expiration.orElse(0) - Time.currentTime();
        if (ttlSeconds <= 0) {
            return null;
        }
        return ActionLinks.shortLink(uri, realmName, service.store(realmName, query, ttlSeconds));
    }

    private EmailSenderProvider delegate() {
        EmailSenderProvider defaultSender = session.getProvider(EmailSenderProvider.class, "default");
        if (defaultSender == null) {
            throw new IllegalStateException("Default email sender provider 'default' is not available. "
                    + "Activate this extension with --spi-email-sender--provider-default=cloudiam-url-shortener; "
                    + "do NOT use --spi-email-sender--provider, which makes Keycloak load only this provider "
                    + "and removes the built-in 'default' sender it delegates to.");
        }
        return defaultSender;
    }

    @Override
    public void close() {
        // nothing to close; the delegate is managed by the session
    }
}
