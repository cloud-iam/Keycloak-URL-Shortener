package com.cloudiam.keycloak.urlshortener.rest;

import com.cloudiam.keycloak.urlshortener.ShortLinkConstants;
import com.cloudiam.keycloak.urlshortener.service.ShortCodeGenerator;
import com.cloudiam.keycloak.urlshortener.service.ShortLinkService;
import com.cloudiam.keycloak.urlshortener.storage.InMemoryShortLinkStore;
import jakarta.ws.rs.core.Response;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.keycloak.forms.login.LoginFormsProvider;
import org.keycloak.models.KeycloakSession;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("ShortLinkResource - redirect, themed 404, reflection safety & realm scoping")
class ShortLinkResourceTest {

    private static final long TTL = 900;
    private static final String REALM = "demo";
    private static final String PREFIX = "https://idp.example.com/realms/demo/login-actions/action-token?";
    private static final String QUERY = "key=example-not-a-real-token";
    /** Stand-in for the realm theme's rendered error page (never contains the requested code). */
    private static final String THEMED_PAGE_HTML = "<html><body>themed error page</body></html>";

    @Mock
    private KeycloakSession session;
    @Mock
    private LoginFormsProvider loginForms;

    private InMemoryShortLinkStore store;
    private ShortLinkResource resource;

    @BeforeEach
    void setUp() {
        store = new InMemoryShortLinkStore();
        ShortLinkService service = new ShortLinkService(store, new ShortCodeGenerator());
        resource = new ShortLinkResource(session, service, REALM, PREFIX);

        // The redirect path never touches the session; only the 404 path renders the themed page.
        lenient().when(session.getProvider(LoginFormsProvider.class)).thenReturn(loginForms);
        lenient().when(loginForms.setError(anyString())).thenReturn(loginForms);
        lenient().when(loginForms.createErrorPage(any(Response.Status.class)))
                .thenReturn(Response.status(Response.Status.NOT_FOUND).entity(THEMED_PAGE_HTML).build());
    }

    @Test
    @DisplayName("Valid code returns 302 to the action link with hardening headers")
    void validCodeRedirects() {
        store.store(REALM, "validCodeAAAAAAAAAAAAA", QUERY, TTL);

        Response response = resource.resolve("validCodeAAAAAAAAAAAAA");

        assertThat(response.getStatus()).isEqualTo(302);
        assertThat(response.getLocation()).hasToString(PREFIX + QUERY);
        assertThat(response.getHeaderString("Cache-Control")).isEqualTo("no-store");
        assertThat(response.getHeaderString("Referrer-Policy")).isEqualTo("no-referrer");
        verify(session, never()).getProvider(LoginFormsProvider.class);
    }

    @Test
    @DisplayName("Unknown code returns a themed 404 with hardening headers")
    void unknownCodeReturns404() {
        Response response = resource.resolve("unknownCodeAAAAAAAAAAA");

        assertThat(response.getStatus()).isEqualTo(404);
        assertThat(response.getLocation()).isNull();
        assertThat(response.getHeaderString("Cache-Control")).isEqualTo("no-store");
        assertThat(response.getHeaderString("Referrer-Policy")).isEqualTo("no-referrer");
        assertThat(String.valueOf(response.getEntity())).isEqualTo(THEMED_PAGE_HTML);
        // The page is rendered from a fixed i18n key, never the requested code.
        verify(loginForms).setError(ShortLinkConstants.ERROR_MESSAGE_KEY);
    }

    @Test
    @DisplayName("REFLECTED-XSS DEFENCE: malicious code is never passed to the error page")
    void maliciousCodeNotReflected() {
        String payload = "<script>alert(document.cookie)</script>";

        Response response = resource.resolve(payload);

        assertThat(response.getStatus()).isEqualTo(404);
        assertThat(String.valueOf(response.getEntity()))
                .doesNotContain("<script>")
                .doesNotContain(payload);

        // Whatever the input, the only message ever set is the fixed key (the code is never reflected).
        ArgumentCaptor<String> messageKey = ArgumentCaptor.forClass(String.class);
        verify(loginForms).setError(messageKey.capture());
        assertThat(messageKey.getValue())
                .isEqualTo(ShortLinkConstants.ERROR_MESSAGE_KEY)
                .doesNotContain(payload);
    }

    @Test
    @DisplayName("OPEN-REDIRECT DEFENCE: whatever is stored, the redirect stays on the realm's action-token endpoint")
    void redirectStaysOnActionEndpoint() {
        store.store(REALM, "poisonCodeAAAAAAAAAAAA", "@evil.com/", TTL);

        Response response = resource.resolve("poisonCodeAAAAAAAAAAAA");

        assertThat(response.getStatus()).isEqualTo(302);
        assertThat(response.getLocation().getHost()).isEqualTo("idp.example.com");
        assertThat(response.getLocation().getPath()).isEqualTo("/realms/demo/login-actions/action-token");
    }

    @Test
    @DisplayName("TENANT ISOLATION: a code from another realm is not resolvable here (themed 404)")
    void crossRealmCodeReturns404() {
        store.store("otherRealm", "otherRealmCodeAAAAAAA", QUERY, TTL);

        Response response = resource.resolve("otherRealmCodeAAAAAAA");

        assertThat(response.getStatus()).isEqualTo(404);
    }

    @Test
    @DisplayName("Expired code returns a themed 404")
    void expiredCodeReturns404() {
        store.store(REALM, "expireCodeAAAAAAAAAAAA", QUERY, TTL);
        store.advanceSeconds(TTL + 1);

        Response response = resource.resolve("expireCodeAAAAAAAAAAAA");

        assertThat(response.getStatus()).isEqualTo(404);
    }
}
