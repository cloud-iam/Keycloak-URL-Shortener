package com.cloudiam.keycloak.urlshortener.email;

import com.cloudiam.keycloak.urlshortener.service.ShortCodeGenerator;
import com.cloudiam.keycloak.urlshortener.service.ShortLinkService;
import com.cloudiam.keycloak.urlshortener.storage.InMemoryShortLinkStore;
import jakarta.ws.rs.core.UriBuilder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.keycloak.authentication.actiontoken.ActionTokenHandler;
import org.keycloak.common.util.Time;
import org.keycloak.email.EmailSenderProvider;
import org.keycloak.jose.jws.JWSInput;
import org.keycloak.models.KeycloakContext;
import org.keycloak.models.KeycloakSession;
import org.keycloak.models.KeycloakUriInfo;
import org.keycloak.models.RealmModel;
import org.keycloak.models.TokenManager;
import org.keycloak.representations.JsonWebToken;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
@DisplayName("UrlShortenerEmailSenderProvider - which links are shortened")
class UrlShortenerEmailSenderProviderTest {

    private static final String BASE = "https://idp.example.com/";
    private static final String ACTION_PATH = "realms/demo/login-actions/action-token?key=";
    private static final String SIGNATURE = "c2lnbmVkLWJ5LXRoZS1yZWFsbQ";
    private static final Pattern SHORT_LINK = Pattern.compile("https://idp\\.example\\.com/realms/demo/s/([A-Za-z0-9_-]{22})");

    @Mock
    private KeycloakSession session;
    @Mock
    private KeycloakContext context;
    @Mock
    private RealmModel realm;
    @Mock
    private KeycloakUriInfo uri;
    @Mock
    private EmailSenderProvider smtp;
    @Mock
    private TokenManager tokens;
    @Mock
    private ActionTokenHandler<?> resetCredentials;

    private InMemoryShortLinkStore store;
    private UrlShortenerEmailSenderProvider sender;

    @BeforeEach
    void setUp() {
        lenient().when(session.getContext()).thenReturn(context);
        lenient().when(context.getRealm()).thenReturn(realm);
        lenient().when(context.getUri()).thenReturn(uri);
        lenient().when(realm.getName()).thenReturn("demo");
        lenient().when(uri.getBaseUriBuilder()).thenAnswer(invocation -> UriBuilder.fromUri(BASE));
        lenient().when(session.getProvider(EmailSenderProvider.class, "default")).thenReturn(smtp);
        // Stands in for the realm's signature check: only tokens ending with SIGNATURE are valid
        lenient().when(session.tokens()).thenReturn(tokens);
        lenient().when(tokens.decode(anyString(), eq(JsonWebToken.class))).thenAnswer(invocation -> {
            String token = invocation.getArgument(0);
            return token.endsWith("." + SIGNATURE) ? new JWSInput(token).readJsonContent(JsonWebToken.class) : null;
        });
        lenient().doReturn(resetCredentials).when(session).getProvider(ActionTokenHandler.class, "reset-credentials");

        store = new InMemoryShortLinkStore();
        ShortLinkService service = new ShortLinkService(store, new ShortCodeGenerator());
        sender = new UrlShortenerEmailSenderProvider(session, service);
    }

    @Test
    @DisplayName("The realm's action-token link is replaced by a short link on the same host")
    void shortensActionLink() throws Exception {
        String text = sendAndCaptureText("Reset your password: " + actionLink(3600) + "&client_id=app\n");

        assertThat(text).doesNotContain("login-actions").containsPattern(SHORT_LINK);
        assertThat(store.size()).isOne();
    }

    @Test
    @DisplayName("FORGERY: an action link whose token the realm did not sign is left untouched")
    void leavesForgedActionLinks() throws Exception {
        String forged = token(3_000_000_000L).replace(SIGNATURE, "Zm9yZ2Vk");
        String body = BASE + ACTION_PATH + forged + "&padding=" + "x".repeat(1000);

        assertThat(sendAndCaptureText(body)).isEqualTo(body);
        assertThat(store.size()).isZero();
    }

    @Test
    @DisplayName("A link whose token the realm signed but that is no action token (a refresh token) is left untouched")
    void leavesOtherSignedTokens() throws Exception {
        String body = BASE + ACTION_PATH + token(3600, "Refresh");

        assertThat(sendAndCaptureText(body)).isEqualTo(body);
        assertThat(store.size()).isZero();
    }

    @Test
    @DisplayName("An action link longer than Keycloak's is left untouched")
    void leavesOversizedActionLinks() throws Exception {
        String body = actionLink(3600) + "&padding=" + "x".repeat(5000);

        assertThat(sendAndCaptureText(body)).isEqualTo(body);
        assertThat(store.size()).isZero();
    }

    @Test
    @DisplayName("An HTML-escaped action link gets the text part's short link, stored with plain ampersands")
    void htmlEscapedLinkSharesTheTextCode() throws Exception {
        String token = token(3600);
        String link = BASE + ACTION_PATH + token + "&client_id=app";
        sender.send(Map.of(), "alice@example.com", "subject", link, "<a href=\"" + link.replace("&", "&amp;") + "\">reset</a>");
        ArgumentCaptor<String> text = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> html = ArgumentCaptor.forClass(String.class);
        verify(smtp).send(any(), eq("alice@example.com"), anyString(), text.capture(), html.capture());

        Matcher textLink = SHORT_LINK.matcher(text.getValue());
        Matcher htmlLink = SHORT_LINK.matcher(html.getValue());
        assertThat(textLink.find()).isTrue();
        assertThat(htmlLink.find()).isTrue();
        assertThat(htmlLink.group(1)).isEqualTo(textLink.group(1));
        assertThat(store.size()).isOne();
        assertThat(store.get("demo", textLink.group(1))).contains("key=" + token + "&client_id=app");
    }

    @Test
    @DisplayName("A short link lives exactly as long as its action token")
    void expiresWithTheActionToken() throws Exception {
        Matcher shortLink = SHORT_LINK.matcher(sendAndCaptureText(actionLink(43200)));
        assertThat(shortLink.find()).isTrue();
        String code = shortLink.group(1);

        store.advanceSeconds(43200 - 10);
        assertThat(store.get("demo", code)).as("still valid well after 15 minutes").isPresent();
        store.advanceSeconds(20);
        assertThat(store.get("demo", code)).as("expired with the token").isEmpty();
    }

    @Test
    @DisplayName("An action link with an expired, missing or unreadable token is left untouched")
    void leavesLinksWithoutAValidExpiration() throws Exception {
        String body = String.join("\n",
                actionLink(-10),
                BASE + "realms/demo/login-actions/action-token?client_id=app",
                BASE + ACTION_PATH + "not-a-token");

        assertThat(sendAndCaptureText(body)).isEqualTo(body);
        assertThat(store.size()).isZero();
    }

    @Test
    @DisplayName("OPEN-REDIRECT DEFENCE: links to other hosts, other realms or other pages are left untouched")
    void leavesOtherLinksUntouched() throws Exception {
        String token = token(3600);
        String body = String.join("\n",
                "https://evil.example.com/" + ACTION_PATH + token,
                BASE + "realms/other/login-actions/action-token?key=" + token,
                BASE + "realms/demo/account/",
                "https://cdn.example.com/logo.png",
                "https://idp.example.com.evil.example/" + ACTION_PATH + token);

        assertThat(sendAndCaptureText(body)).isEqualTo(body);
        assertThat(store.size()).isZero();
    }

    @Test
    @DisplayName("Without a realm in context, the email is sent unchanged")
    void sendsUnchangedWithoutRealm() throws Exception {
        lenient().when(context.getRealm()).thenReturn(null);

        String link = actionLink(3600);
        assertThat(sendAndCaptureText(link)).isEqualTo(link);
    }

    private static String actionLink(long expiresIn) {
        return BASE + ACTION_PATH + token(expiresIn);
    }

    /** A stand-in for an action token signed by the realm: only its expiration is read. */
    private static String token(long expiresIn) {
        return token(expiresIn, "reset-credentials");
    }

    private static String token(long expiresIn, String type) {
        Base64.Encoder encoder = Base64.getUrlEncoder().withoutPadding();
        String header = encoder.encodeToString("{\"alg\":\"HS512\"}".getBytes(StandardCharsets.UTF_8));
        String payload = encoder.encodeToString(
                ("{\"typ\":\"" + type + "\",\"exp\":" + (Time.currentTime() + expiresIn) + "}")
                        .getBytes(StandardCharsets.UTF_8));
        return header + "." + payload + "." + SIGNATURE;
    }

    private String sendAndCaptureText(String text) throws Exception {
        sender.send(Map.of(), "alice@example.com", "subject", text, null);
        ArgumentCaptor<String> captured = ArgumentCaptor.forClass(String.class);
        verify(smtp).send(any(), eq("alice@example.com"), anyString(), captured.capture(), any());
        return captured.getValue();
    }
}
