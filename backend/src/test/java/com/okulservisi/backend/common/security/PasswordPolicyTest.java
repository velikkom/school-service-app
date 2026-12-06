package com.okulservisi.backend.common.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.okulservisi.backend.common.validation.PasswordPolicy;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

/** Güvenlik denetimi D-3: karakter ve UTF-8 bayt sınırları ayrı uygulanır (BCrypt 72 bayt). */
class PasswordPolicyTest {

    /** Her çalıştırmada üretilen sentetik girdi: büyük/küçük harf, rakam ve sembol içerir. */
    private static String generated(int length) {
        String pool = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789-_.!";
        var random = new java.security.SecureRandom();
        StringBuilder sb = new StringBuilder("Aa1-");
        while (sb.length() < length) {
            sb.append(pool.charAt(random.nextInt(pool.length())));
        }
        return sb.toString();
    }

    @Test
    void minimumIsCountedInCharactersNotBytes() {
        String turkish = "ğüşıöçĞÜŞİ"; // 10 karakter, 20 bayt
        assertThat(turkish.codePointCount(0, turkish.length())).isEqualTo(10);
        assertThat(PasswordPolicy.isAcceptable(turkish)).isTrue();
        assertThat(PasswordPolicy.violation(generated(9))).isPresent(); // 9 karakter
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
        assertThat(PasswordPolicy.isAcceptable(generated(24))).isTrue();
    }
}
