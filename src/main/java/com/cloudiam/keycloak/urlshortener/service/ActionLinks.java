package com.cloudiam.keycloak.urlshortener.service;

import com.cloudiam.keycloak.urlshortener.ShortLinkConstants;
import jakarta.ws.rs.core.UriInfo;
import org.keycloak.authentication.actiontoken.ActionTokenHandler;
import org.keycloak.models.KeycloakSession;
import org.keycloak.representations.JsonWebToken;
import org.keycloak.services.resources.LoginActionsService;

import java.util.Arrays;
import java.util.OptionalLong;

/** Keycloak's action-token links (reset password, verify email, required actions...): the only links shortened. */
public final class ActionLinks {

    private ActionLinks() {
    }

    /** The start of the realm's action-token links, built as Keycloak builds them, up to the query. */
    public static String prefix(UriInfo uri, String realmName) {
        return LoginActionsService.actionTokenProcessor(uri).build(realmName) + "?";
    }

    /**
     * Expiration (epoch seconds) of the action token in the link's {@code key} parameter, if the realm signed it and
     * Keycloak handles its type, as when the link is opened: an email can also carry text that only looks like an
     * action link, such as a user attribute, and other tokens the realm signs, such as refresh tokens.
     */
    public static OptionalLong expiration(KeycloakSession session, String query) {
        return Arrays.stream(query.split("&"))
                .filter(param -> param.startsWith("key="))
                .findFirst()
                .map(param -> param.substring("key=".length()))
                .map(token -> session.tokens().decode(token, JsonWebToken.class))
                .filter(jwt -> jwt.getType() != null && session.getProvider(ActionTokenHandler.class, jwt.getType()) != null)
                .map(JsonWebToken::getExp)
                .map(OptionalLong::of)
                .orElse(OptionalLong.empty());
    }

    public static String shortLink(UriInfo uri, String realmName, String code) {
        return uri.getBaseUriBuilder()
                .path("realms").path("{realm}").path(ShortLinkConstants.PATH_SEGMENT).path("{code}")
                .build(realmName, code)
                .toString();
    }
}
