package com.cloudiam.keycloak.urlshortener.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.icegreen.greenmail.configuration.GreenMailConfiguration;
import com.icegreen.greenmail.junit5.GreenMailExtension;
import com.icegreen.greenmail.store.FolderException;
import com.icegreen.greenmail.util.ServerSetupTest;
import dasniko.testcontainers.keycloak.KeycloakContainer;
import jakarta.mail.MessagingException;
import jakarta.mail.Multipart;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.slf4j.Logger;
import org.testcontainers.containers.output.Slf4jLogConsumer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static com.cloudiam.keycloak.urlshortener.TestConfig.REALM;
import static com.cloudiam.keycloak.urlshortener.TestConfig.getKeycloakDockerImage;
import static org.assertj.core.api.Assertions.assertThat;
import static org.slf4j.LoggerFactory.getLogger;

/**
 * End-to-end tests proving the full flow against a real Keycloak: our provider is selected as the
 * email sender, the long links inside outgoing emails are replaced by short links, and opening a
 * short link returns a {@code 302} redirect to the original Keycloak action URL.
 *
 * <p>The extension wraps the {@code emailSender} SPI, so it shortens <em>every</em> outgoing email
 * regardless of which feature produced it. These tests exercise three distinct Keycloak-native email
 * paths to confirm that breadth:</p>
 * <ol>
 *   <li><b>email verification</b> (registration), triggered via the admin {@code execute-actions-email};</li>
 *   <li><b>password update</b>, same admin entry point;</li>
 *   <li><b>password reset</b>, through the genuine unauthenticated "forgot password" flow.</li>
 * </ol>
 *
 * <p>Requires Docker (TestContainers). The extension classes are loaded from {@code target/classes}
 * and activated with {@code KC_SPI_EMAIL_SENDER__PROVIDER_DEFAULT=cloudiam-url-shortener}.</p>
 */
@Testcontainers
class UrlShortenerEmailIntegrationTest {

    private static final Logger LOGGER = getLogger(UrlShortenerEmailIntegrationTest.class);

    private static final Pattern SHORT_LINK = Pattern.compile("/realms/" + REALM + "/s/([A-Za-z0-9_-]{22})");

    private static final ObjectMapper MAPPER = new ObjectMapper();

    static {
        // Make the host GreenMail SMTP port reachable from inside the Keycloak container.
        org.testcontainers.Testcontainers.exposeHostPorts(3025);
    }

    @RegisterExtension
    static GreenMailExtension greenMail = new GreenMailExtension(ServerSetupTest.SMTP)
            .withConfiguration(GreenMailConfiguration.aConfig().withUser("user", "admin"))
            .withPerMethodLifecycle(false);

    @Container
    private static final KeycloakContainer KEYCLOAK = new KeycloakContainer(getKeycloakDockerImage())
            .withAdminUsername("admin")
            .withAdminPassword("admin")
            // testcontainers-keycloak bootstraps the admin the Keycloak 26+ way; the KEYCLOAK_ADMIN
            // env vars keep the admin user available on the 25.x matrix entry as well.
            .withEnv("KEYCLOAK_ADMIN", "admin")
            .withEnv("KEYCLOAK_ADMIN_PASSWORD", "admin")
            .withProviderClassesFrom("target/classes")
            .withRealmImportFile("realm-export.json")
            // provider-default (NOT provider: that would load only our provider and remove the
            // built-in 'default' sender we delegate to). Both env var formats are set so the test
            // works across the compatibility matrix: '--' format (Keycloak >= 26.3) and
            // single-dash format (25.x / 26.0).
            .withEnv("KC_SPI_EMAIL_SENDER__PROVIDER_DEFAULT", "cloudiam-url-shortener")
            .withEnv("KC_SPI_EMAIL_SENDER_PROVIDER_DEFAULT", "cloudiam-url-shortener")
            .withLogConsumer(new Slf4jLogConsumer(LOGGER).withSeparateOutputStreams())
            .withStartupTimeout(Duration.ofSeconds(300));

    private final HttpClient http = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

    @AfterEach
    void cleanUp() throws FolderException {
        greenMail.purgeEmailFromAllMailboxes();
    }

    @Test
    @DisplayName("Password-update action email is shortened and the short link resolves to the original action URL")
    void updatePasswordActionLinkIsShortenedAndResolves() throws Exception {
        String token = adminToken();
        String userId = findUserId(token, "alice");

        triggerExecuteActionsEmail(token, userId, "UPDATE_PASSWORD");

        assertLatestEmailShortLinkResolvesToAction();
    }

    @Test
    @DisplayName("Email-verification action email is shortened and the short link resolves to the original action URL")
    void verifyEmailActionLinkIsShortenedAndResolves() throws Exception {
        String token = adminToken();
        String userId = findUserId(token, "alice");

        triggerExecuteActionsEmail(token, userId, "VERIFY_EMAIL");

        assertLatestEmailShortLinkResolvesToAction();
    }

    @Test
    @DisplayName("Forgot-password reset email is shortened and the short link resolves to the original action URL")
    void forgotPasswordResetLinkIsShortenedAndResolves() throws Exception {
        triggerForgotPassword("alice");

        assertLatestEmailShortLinkResolvesToAction();
    }

    @Test
    @DisplayName("The text and HTML parts carry the same short link, leading to the action link with its full query")
    void htmlAndTextLinksLeadToTheFullActionLink() throws Exception {
        // The reset email's link carries client_id and tab_id, which the HTML part escapes as &amp;
        // Another user than the other reset test: Keycloak 26.8.4+ limits reset emails per user
        triggerForgotPassword("bob");
        assertThat(greenMail.waitForIncomingEmail(10_000, 1)).isTrue();
        String textCode = shortCodeIn(firstEmailPart("text/plain"));
        String htmlCode = shortCodeIn(firstEmailPart("text/html"));

        assertThat(htmlCode).isEqualTo(textCode);
        String location = resolve(htmlCode).headers().firstValue("location").orElse("");
        assertThat(location).contains("&client_id=test-webapp&tab_id=").doesNotContain("&amp;");
    }

    @Test
    @DisplayName("A short link expires with its action token")
    void shortLinkExpiresWithTheActionToken() throws Exception {
        String token = adminToken();
        String userId = findUserId(token, "alice");

        triggerExecuteActionsEmail(token, userId, "UPDATE_PASSWORD", 10);
        assertThat(greenMail.waitForIncomingEmail(10_000, 1)).isTrue();
        Matcher matcher = SHORT_LINK.matcher(firstEmailBody());
        assertThat(matcher.find()).isTrue();
        String code = matcher.group(1);

        assertThat(resolve(code).statusCode()).isEqualTo(302);
        Thread.sleep(12_000);
        assertThat(resolve(code).statusCode()).isEqualTo(404);
    }

    @Test
    @DisplayName("An unknown short code returns 404")
    void unknownShortCodeReturns404() throws Exception {
        String shortUrl = KEYCLOAK.getAuthServerUrl() + "/realms/" + REALM + "/s/AAAAAAAAAAAAAAAAAAAAAA";
        HttpResponse<Void> response = http.send(
                HttpRequest.newBuilder(URI.create(shortUrl)).GET().build(),
                HttpResponse.BodyHandlers.discarding());
        assertThat(response.statusCode()).isEqualTo(404);
    }

    // ---- shared assertions ----

    /**
     * Asserts that the most recent email carries a short link in place of the long action URL, and
     * that opening the short link redirects (302) to the original {@code /login-actions/action} URL
     * with the {@code no-store} hardening header.
     */
    private void assertLatestEmailShortLinkResolvesToAction() throws Exception {
        assertThat(greenMail.waitForIncomingEmail(10_000, 1)).isTrue();
        String body = firstEmailBody();

        Matcher matcher = SHORT_LINK.matcher(body);
        assertThat(matcher.find())
                .as("email body should contain a shortened link; body was:\n%s", body)
                .isTrue();
        String code = matcher.group(1);

        // The long action URL must not be present in plain form.
        assertThat(body).doesNotContain("/login-actions/action");

        // Opening the short link must redirect (302) to the original action URL.
        String shortUrl = KEYCLOAK.getAuthServerUrl() + "/realms/" + REALM + "/s/" + code;
        HttpResponse<Void> redirect = http.send(
                HttpRequest.newBuilder(URI.create(shortUrl)).GET().build(),
                HttpResponse.BodyHandlers.discarding());

        assertThat(redirect.statusCode()).isEqualTo(302);
        String location = redirect.headers().firstValue("location").orElse("");
        assertThat(location).contains("/realms/" + REALM + "/login-actions/action");
        assertThat(redirect.headers().firstValue("cache-control")).hasValue("no-store");
    }

    // ---- triggers ----

    private void triggerExecuteActionsEmail(String token, String userId, String action) throws Exception {
        triggerExecuteActionsEmail(token, userId, action, null);
    }

    private void triggerExecuteActionsEmail(String token, String userId, String action, Integer lifespan)
            throws Exception {
        HttpRequest request = HttpRequest.newBuilder(
                        URI.create(KEYCLOAK.getAuthServerUrl() + "/admin/realms/" + REALM
                                + "/users/" + userId + "/execute-actions-email"
                                + (lifespan == null ? "" : "?lifespan=" + lifespan)))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "application/json")
                .PUT(HttpRequest.BodyPublishers.ofString("[\"" + action + "\"]"))
                .build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode())
                .as("execute-actions-email failed: %s", response.body())
                .isEqualTo(204);
    }

    /**
     * Drives the genuine unauthenticated "forgot password" flow: opens an auth session for the
     * built-in {@code account-console} client, follows the "Forgot password?" link to the reset
     * form, and posts the username. This is the real end-user entry point that triggers Keycloak's
     * reset-credentials email, as opposed to the admin {@code execute-actions-email}.
     */
    private void triggerForgotPassword(String username) throws Exception {
        // A manual cookie jar replays the auth-session cookies across the flow steps. We cannot use
        // a JDK CookieManager here: Keycloak sets the cookie Domain to 'localhost.local', which does
        // not domain-match the request host 'localhost', so the manager would silently drop them.
        CookieJar jar = new CookieJar();

        // 'test-webapp' is a plain public client from the realm import: unlike the built-in
        // account-console it does not enforce PKCE, so the auth endpoint renders the login page (200).
        String base = KEYCLOAK.getAuthServerUrl();
        String redirectUri = base + "/realms/" + REALM + "/account/";
        String authUrl = base + "/realms/" + REALM + "/protocol/openid-connect/auth"
                + "?client_id=test-webapp"
                + "&redirect_uri=" + enc(redirectUri)
                + "&response_type=code&scope=openid";

        String loginPage = getForBody(jar, authUrl);
        String resetUrl = absolute(base, extract(loginPage, "href=\"([^\"]*reset-credentials[^\"]*)\"",
                "reset-credentials link on the login page"));

        String resetPage = getForBody(jar, resetUrl);
        String formAction = absolute(base, extract(resetPage, "action=\"([^\"]*)\"",
                "form action on the reset-password page"));

        HttpResponse<String> submit = http.send(
                HttpRequest.newBuilder(URI.create(formAction))
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .header("Cookie", jar.header())
                        .POST(HttpRequest.BodyPublishers.ofString("username=" + enc(username)))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
        // Keycloak answers the reset form with a 200 info page ("you'll receive an email") and sends
        // the mail; any non-error status confirms the flow accepted the request.
        assertThat(submit.statusCode())
                .as("reset-credentials submit failed: %s", submit.body())
                .isLessThan(400);
    }

    /** Sends a GET carrying the jar's cookies, stores any returned cookies, and returns the body. */
    private String getForBody(CookieJar jar, String url) throws Exception {
        HttpResponse<String> response = http.send(
                HttpRequest.newBuilder(URI.create(url)).header("Cookie", jar.header()).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode())
                .as("GET %s returned %d", url, response.statusCode())
                .isEqualTo(200);
        jar.storeFrom(response);
        return response.body();
    }

    /** Minimal cookie store keyed by name, ignoring domain/path so it survives Keycloak's quirks. */
    private static final class CookieJar {
        private final java.util.Map<String, String> cookies = new java.util.LinkedHashMap<>();

        void storeFrom(HttpResponse<?> response) {
            for (String setCookie : response.headers().allValues("set-cookie")) {
                String pair = setCookie.split(";", 2)[0];
                int eq = pair.indexOf('=');
                if (eq > 0) {
                    cookies.put(pair.substring(0, eq).trim(), pair.substring(eq + 1).trim());
                }
            }
        }

        String header() {
            return cookies.entrySet().stream()
                    .map(e -> e.getKey() + "=" + e.getValue())
                    .collect(Collectors.joining("; "));
        }
    }

    // ---- helpers ----

    private HttpResponse<Void> resolve(String code) throws Exception {
        return http.send(HttpRequest.newBuilder(
                        URI.create(KEYCLOAK.getAuthServerUrl() + "/realms/" + REALM + "/s/" + code)).GET().build(),
                HttpResponse.BodyHandlers.discarding());
    }

    private String adminToken() throws Exception {
        String form = "grant_type=password&client_id=admin-cli"
                + "&username=" + enc(KEYCLOAK.getAdminUsername())
                + "&password=" + enc(KEYCLOAK.getAdminPassword());
        HttpRequest request = HttpRequest.newBuilder(
                        URI.create(KEYCLOAK.getAuthServerUrl() + "/realms/master/protocol/openid-connect/token"))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(form))
                .build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(200);
        return MAPPER.readTree(response.body()).get("access_token").asText();
    }

    private String findUserId(String token, String username) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(
                        URI.create(KEYCLOAK.getAuthServerUrl() + "/admin/realms/" + REALM
                                + "/users?exact=true&username=" + enc(username)))
                .header("Authorization", "Bearer " + token)
                .GET()
                .build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(200);
        JsonNode users = MAPPER.readTree(response.body());
        assertThat(users.isArray() && users.size() == 1).as("expected exactly one user").isTrue();
        return users.get(0).get("id").asText();
    }

    private static String extract(String html, String regex, String what) {
        Matcher matcher = Pattern.compile(regex).matcher(html);
        assertThat(matcher.find()).as("could not find the %s", what).isTrue();
        // HTML attributes escape '&' as '&amp;'; restore it so the URL query parses.
        return matcher.group(1).replace("&amp;", "&");
    }

    private static String absolute(String base, String url) {
        return url.startsWith("http") ? url : base + url;
    }

    private static String shortCodeIn(String body) {
        Matcher matcher = SHORT_LINK.matcher(body);
        assertThat(matcher.find()).as("no short link in:\n%s", body).isTrue();
        return matcher.group(1);
    }

    private String firstEmailPart(String mimeType) throws Exception {
        Multipart multipart = (Multipart) greenMail.getReceivedMessages()[0].getContent();
        for (int i = 0; i < multipart.getCount(); i++) {
            if (multipart.getBodyPart(i).isMimeType(mimeType)) {
                return partContent(multipart, i);
            }
        }
        throw new AssertionError("no " + mimeType + " part in the email");
    }

    private String firstEmailBody() throws Exception {
        MimeMessage message = greenMail.getReceivedMessages()[0];
        Object content = message.getContent();
        if (content instanceof Multipart multipart) {
            return IntStream.range(0, multipart.getCount())
                    .mapToObj(i -> partContent(multipart, i))
                    .collect(Collectors.joining("\n"));
        }
        return String.valueOf(content);
    }

    private static String partContent(Multipart multipart, int index) {
        try {
            return String.valueOf(multipart.getBodyPart(index).getContent());
        } catch (MessagingException | IOException e) {
            throw new IllegalStateException("Cannot read email body part " + index, e);
        }
    }

    private static String enc(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
