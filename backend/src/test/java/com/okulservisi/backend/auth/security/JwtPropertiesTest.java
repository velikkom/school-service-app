package com.okulservisi.backend.auth.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.security.SecureRandom;
import java.util.Base64;
import org.junit.jupiter.api.Test;

/**
 * docs/SECURITY.md "Sırlar ve başlangıç kontrolleri": JWT_SECRET yoksa, örnek değerse, Base64 değilse,
 * çözüldüğünde 32 bayttan kısaysa veya düşük entropiliyse uygulama başlamayı reddeder (fail-fast).
 * docs/TEST_PLAN.md eşleştirmesi: T-20. Güvenlik denetimi: K-1.
 *
 * <p>Birim testi; uygulama bağlamının aynı kuralla açılmadığı ayrıca
 * {@code com.okulservisi.backend.security.StartupSecretsContextTest} ile doğrulanır.
 */
class JwtPropertiesTest {

    private static String randomBase64(int bytes) {
        byte[] b = new byte[bytes];
        new SecureRandom().nextBytes(b);
        return Base64.getEncoder().encodeToString(b);
    }

    private static JwtProperties withSecret(String secret) {
        JwtProperties properties = new JwtProperties();
        properties.setSecret(secret);
        return properties;
    }

    @Test
    void validate_whenSecretIsNull_throwsFailFast() {
        assertThatThrownBy(withSecret(null)::validate)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("JWT_SECRET");
    }

    @Test
    void validate_whenSecretIsBlank_throwsFailFast() {
        assertThatThrownBy(withSecret("   ")::validate)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("JWT_SECRET");
    }

    @Test
    void validate_whenSecretIsEnvExamplePlaceholder_throwsFailFast() {
        // .env.example'daki örnek değer: Base64 olarak çözülemez ama UTF-8 olarak 51 bayttır. Önceki
        // sürüm bunu kabul ediyordu (K-1).
        assertThatThrownBy(withSecret("REPLACE_WITH_RANDOM_BASE64_SECRET_AT_LEAST_32_BYTES")::validate)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("örnek/yer tutucu");
    }

    @Test
    void validate_whenSecretIsLongPlainText_notBase64_throwsFailFast() {
        assertThatThrownBy(withSecret("this is a long plain text secret that is not base64!")::validate)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Base64");
    }

    @Test
    void validate_whenBase64Secret_decodesToFewerThan32Bytes_throwsFailFast() {
        assertThatThrownBy(withSecret(randomBase64(16))::validate)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("32 bayt");
    }

    @Test
    void validate_whenBase64Secret_isLowEntropy_throwsFailFast() {
        assertThatThrownBy(withSecret(Base64.getEncoder().encodeToString(new byte[48]))::validate)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("entropi");
    }

    @Test
    void validate_whenSecretIsRandom32Bytes_doesNotThrow_andExposesDecodedKey() {
        String secret = randomBase64(32);
        JwtProperties properties = withSecret(secret);

        assertThatCode(properties::validate).doesNotThrowAnyException();
        assertThat(properties.resolveKeyBytes()).isEqualTo(Base64.getDecoder().decode(secret));
    }

    @Test
    void validate_errorMessage_neverContainsTheSecretValue() {
        String secret = randomBase64(16);
        assertThatThrownBy(withSecret(secret)::validate).hasMessageNotContaining(secret);
    }
}
