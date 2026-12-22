package com.cloudiam.keycloak.urlshortener.rest;

import com.cloudiam.keycloak.urlshortener.ShortLinkConstants;
import com.cloudiam.keycloak.urlshortener.service.ShortLinkService;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.core.Response;
import org.jboss.logging.Logger;
import org.keycloak.forms.login.LoginFormsProvider;
import org.keycloak.models.KeycloakSession;

import java.net.URI;
import java.util.Optional;

/**
 * Resolves a short link and 302-redirects to the realm's action-token endpoint with the stored query
 * ({@code GET /realms/{realm}/s/{code}}). Hardening: code never reflected (no XSS), no-store + no-referrer.
 * Unknown or expired links render a themed, localized 404 page from the realm theme.
 *
 * <p>No event is recorded: a code is as good as the action token while it lives, and anyone can request
 * unknown codes. Keycloak records its own event when the action token is used.</p>
 */
public class ShortLinkResource {

    private static final Logger LOGGER = Logger.getLogger(ShortLinkResource.class);

    private final KeycloakSession session;
    private final ShortLinkService service;
    private final String realmName;
    private final String actionLinkPrefix;

    public ShortLinkResource(KeycloakSession session, ShortLinkService service, String realmName,
                             String actionLinkPrefix) {
        this.session = session;
        this.service = service;
        this.realmName = realmName;
        this.actionLinkPrefix = actionLinkPrefix;
    }

    @GET
    @Path("/{code}")
    public Response resolve(@PathParam("code") String code) {
        Optional<String> query = service.resolve(realmName, code);
        if (query.isEmpty()) {
            return notFound();
        }
        final URI location;
        try {
            location = URI.create(actionLinkPrefix + query.get());
        } catch (IllegalArgumentException e) {
            LOGGER.warn("Stored action link failed URI parsing; refusing to redirect");
            return notFound();
        }
        return Response.status(Response.Status.FOUND)
                .location(location)
                .header("Cache-Control", "no-store")
                .header("Referrer-Policy", "no-referrer")
                .build();
    }

    /**
     * Themed, localized {@code 404} for unknown or expired links. Renders the realm theme's error
     * page via {@link LoginFormsProvider} with a fixed message key (the requested code is never
     * passed in, so it can never be reflected), then applies the same hardening headers as the
     * redirect path.
     */
    private Response notFound() {
        Response page = session.getProvider(LoginFormsProvider.class)
                .setError(ShortLinkConstants.ERROR_MESSAGE_KEY)
                .createErrorPage(Response.Status.NOT_FOUND);
        return Response.fromResponse(page)
                .header("Cache-Control", "no-store")
                .header("Referrer-Policy", "no-referrer")
                .build();
    }
}
