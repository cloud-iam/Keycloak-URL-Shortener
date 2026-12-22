package com.cloudiam.keycloak.urlshortener.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("EmailUrlRewriter - detection & replacement")
class EmailUrlRewriterTest {

    /** Registrar that records what it was asked to shorten and returns a deterministic stub. */
    private static final class RecordingRegistrar implements Function<String, String> {
        final List<String> seen = new ArrayList<>();
        int counter = 0;

        @Override
        public String apply(String url) {
            seen.add(url);
            // null leaves the URL as is, like the email sender does for links that aren't action links
            return url.startsWith("https://idp.example.com/") ? "https://idp/realms/demo/s/CODE" + (counter++) : null;
        }
    }

    @Test
    @DisplayName("Replaces a long http(s) URL in plain text")
    void replacesPlainTextUrl() {
        RecordingRegistrar registrar = new RecordingRegistrar();
        String body = "Please reset your password: https://idp.example.com/realms/demo/login-actions/action?key=example-not-a-real-token thanks";
        String result = EmailUrlRewriter.rewrite(body, registrar);

        assertThat(result).contains("https://idp/realms/demo/s/CODE0");
        assertThat(result).doesNotContain("login-actions");
        assertThat(result).contains("Please reset your password:").contains("thanks");
    }

    @Test
    @DisplayName("Replaces URL inside an HTML href and link text")
    void replacesHtmlHref() {
        RecordingRegistrar registrar = new RecordingRegistrar();
        String longUrl = "https://idp.example.com/realms/demo/login-actions/action?key=example-not-a-real-token";
        String body = "<a href=\"" + longUrl + "\">" + longUrl + "</a>";
        String result = EmailUrlRewriter.rewrite(body, registrar);

        assertThat(result).doesNotContain(longUrl);
        assertThat(result).contains("href=\"https://idp/realms/demo/s/CODE0\"");
        // Same URL appearing twice must map to the SAME short link (registrar invoked once)
        assertThat(registrar.seen).containsExactly(longUrl);
    }

    @Test
    @DisplayName("Leaves URLs the registrar declines, relative URLs and non-http schemes untouched")
    void leavesNonShortenableUntouched() {
        RecordingRegistrar registrar = new RecordingRegistrar();
        String body = "Logo: <img src=\"/static/logo.png\"> contact mailto:help@example.com short https://x.io/a";
        String result = EmailUrlRewriter.rewrite(body, registrar);
        assertThat(result).isEqualTo(body);
    }

    @Test
    @DisplayName("Handles multiple distinct URLs")
    void handlesMultipleUrls() {
        RecordingRegistrar registrar = new RecordingRegistrar();
        String body = "First https://idp.example.com/realms/demo/aaaaaaaaaaaaaaaaaaaa "
                + "second https://idp.example.com/realms/demo/bbbbbbbbbbbbbbbbbbbb";
        String result = EmailUrlRewriter.rewrite(body, registrar);
        assertThat(registrar.seen).hasSize(2);
        assertThat(result).contains("https://idp/realms/demo/s/CODE0");
        assertThat(result).contains("https://idp/realms/demo/s/CODE1");
    }

    @Test
    @DisplayName("Trims trailing sentence punctuation from detected URLs")
    void trimsTrailingPunctuation() {
        assertThat(EmailUrlRewriter.trimTrailingPunctuation("https://x.io/a).")).isEqualTo("https://x.io/a)");
        assertThat(EmailUrlRewriter.trimTrailingPunctuation("https://x.io/a,")).isEqualTo("https://x.io/a");
        assertThat(EmailUrlRewriter.trimTrailingPunctuation("https://x.io/a")).isEqualTo("https://x.io/a");
    }

    @Test
    @DisplayName("Null/empty bodies are returned unchanged")
    void handlesNullAndEmpty() {
        RecordingRegistrar registrar = new RecordingRegistrar();
        assertThat(EmailUrlRewriter.rewrite(null, registrar)).isNull();
        assertThat(EmailUrlRewriter.rewrite("", registrar)).isEmpty();
        assertThat(EmailUrlRewriter.rewrite("no urls here", registrar)).isEqualTo("no urls here");
        assertThat(registrar.seen).isEmpty();
    }
}
