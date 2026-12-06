package com.okulservisi.backend.common.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.okulservisi.backend.common.validation.PasswordPolicy;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

/** Güvenlik denetimi D-3: karakter ve UTF-8 bayt sınırları ayrı uygulanır (BCrypt 72 bayt). */
class PasswordPolicyTest {

    @Test
    void minimumIsCountedInCharactersNotBytes() {
        String turkish = "ğüşıöçĞÜŞİ"; // 10 karakter, 20 bayt
        assertThat(turkish.codePointCount(0, turkish.length())).isEqualTo(10);
        assertThat(PasswordPolicy.isAcceptable(turkish)).isTrue();
        assertThat(PasswordPolicy.violation("Kisa-Pass")).isPresent(); // 9 karakter; uydurma test değeri ggignore
    }

    @Test
    void maximumIsCountedInUtf8BytesForBcrypt() {
        String atLimit = "ğ".repeat(35) + "ab"; // 72 bayt
        assertThat(atLimit.getBytes(StandardCharsets.UTF_8)).hasSize(72);
        assertThat(PasswordPolicy.isAcceptable(atLimit)).isTrue();
        String overLimit = "ğ".repeat(37); // 37 karakter ama 74 bayt
        assertThat(PasswordPolicy.violation(overLimit)).get().asString().contains("72");
    }

    @Test
    void repeatedAndCommonPasswordsAreRejected() {
        assertThat(PasswordPolicy.isAcceptable("aaaaaaaaaaaa")).isFalse();
        assertThat(PasswordPolicy.isAcceptable("1234567890")).isFalse();
        assertThat(PasswordPolicy.isAcceptable("Str0ng-Test-Passw0rd!")).isTrue(); // uydurma test değeri ggignore
    }
}
