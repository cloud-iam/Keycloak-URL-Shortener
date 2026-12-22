package com.cloudiam.keycloak.urlshortener.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.security.SecureRandom;
import java.util.HashSet;
import java.util.Set;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("ShortCodeGenerator - unpredictability & format validation")
class ShortCodeGeneratorTest {

    private final ShortCodeGenerator generator = new ShortCodeGenerator();

    @Test
    @DisplayName("Codes use only the URL-safe alphabet and have stable length")
    void codesAreUrlSafe() {
        for (int i = 0; i < 1000; i++) {
            String code = generator.generate();
            assertThat(code).matches("[A-Za-z0-9_-]+");
            // 16 random bytes -> 22 Base64 chars (no padding)
            assertThat(code).hasSize(22);
        }
    }

    @Test
    @DisplayName("Codes are unique across a large sample (no collisions / not sequential)")
    void codesAreUnique() {
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 200_000; i++) {
            assertThat(seen.add(generator.generate()))
                    .as("duplicate code generated at iteration %d", i)
                    .isTrue();
        }
    }

    @Test
    @DisplayName("Consecutive codes are not predictable from each other")
    void codesAreNotSequential() {
        String a = generator.generate();
        String b = generator.generate();
        String c = generator.generate();
        assertThat(a).isNotEqualTo(b);
        assertThat(b).isNotEqualTo(c);
        // No common long prefix (would hint at a counter-based scheme)
        assertThat(commonPrefixLength(a, b)).isLessThan(8);
        assertThat(commonPrefixLength(b, c)).isLessThan(8);
    }

    @Test
    @DisplayName("Rejects too-small entropy configuration")
    void rejectsWeakConfiguration() {
        assertThatThrownBy(() -> new ShortCodeGenerator(new SecureRandom(), 4))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("isValidCodeFormat accepts well-formed codes")
    void acceptsValidCodes() {
        assertThat(ShortCodeGenerator.isValidCodeFormat(generator.generate())).isTrue();
        assertThat(ShortCodeGenerator.isValidCodeFormat("abcDEF123_-")).isTrue();
    }

    @Test
    @DisplayName("isValidCodeFormat rejects injection / traversal / malformed input")
    void rejectsMaliciousCodes() {
        assertThat(ShortCodeGenerator.isValidCodeFormat(null)).isFalse();
        assertThat(ShortCodeGenerator.isValidCodeFormat("")).isFalse();
        assertThat(ShortCodeGenerator.isValidCodeFormat("short")).isFalse();          // < 8 chars
        assertThat(ShortCodeGenerator.isValidCodeFormat("../../etc/passwd")).isFalse(); // traversal
        assertThat(ShortCodeGenerator.isValidCodeFormat("abc/def12")).isFalse();       // slash
        assertThat(ShortCodeGenerator.isValidCodeFormat("abc def12")).isFalse();       // space
        assertThat(ShortCodeGenerator.isValidCodeFormat("abc\r\ndef12")).isFalse();    // CRLF
        assertThat(ShortCodeGenerator.isValidCodeFormat("<script>x</script>")).isFalse();
        assertThat(ShortCodeGenerator.isValidCodeFormat("code?a=b&c=d")).isFalse();    // query
        assertThat(ShortCodeGenerator.isValidCodeFormat("a".repeat(129))).isFalse();   // too long
    }

    private static int commonPrefixLength(String a, String b) {
        return (int) IntStream.range(0, Math.min(a.length(), b.length()))
                .takeWhile(i -> a.charAt(i) == b.charAt(i))
                .count();
    }
}
