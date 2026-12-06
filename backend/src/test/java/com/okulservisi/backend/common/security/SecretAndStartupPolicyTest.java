package com.okulservisi.backend.common.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.okulservisi.backend.common.config.secrets.SecretPolicy;
import com.okulservisi.backend.common.config.secrets.StartupConfigurationValidator;
import com.okulservisi.backend.common.crypto.SensitiveDataCipher;
import java.security.SecureRandom;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

/**
 * Güvenlik denetimi K-1 / O-2 / O-4 / D-7: örnek, boş veya zayıf sırlarla uygulama başlamaz; hata
 * mesajları sırrın değerini içermez. Geçerli yapılandırma kabul edilir.
 */
class SecretAndStartupPolicyTest {

    private static final String STRONG_SHARED = "Unit-Test-Only-Shared-Secret-0123456789-abcXYZ";

    private static String randomBase64Key() {
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        return Base64.getEncoder().encodeToString(key);
    }

    private static MockEnvironment env(String... profiles) {
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles(profiles);
        return env;
    }

    @Test
    void placeholderMarkersAreDetected() {
        assertThat(SecretPolicy.isPlaceholder("replace_with_base64_encoded_secret")).isTrue();
        assertThat(SecretPolicy.isPlaceholder("change-me-strong-password")).isTrue();
        assertThat(SecretPolicy.isPlaceholder(STRONG_SHARED)).isFalse();
    }

    @Test
    void sharedSecretMustBeLongAndNonPlaceholder_messageNeverContainsValue() {
        for (String bad : new String[] {"", "short-secret", "change-me-change-me-change-me-change-me"}) {
            assertThatThrownBy(() -> SecretPolicy.requireStrongSharedSecret("INTERNAL_SERVICE_KEY", bad, 32))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("INTERNAL_SERVICE_KEY")
                    .satisfies(ex -> {
                        if (!bad.isEmpty()) {
                            assertThat(ex.getMessage()).doesNotContain(bad);
                        }
                    });
        }
        assertThatCode(() -> SecretPolicy.requireStrongSharedSecret("INTERNAL_SERVICE_KEY", STRONG_SHARED, 32))
                .doesNotThrowAnyException();
    }

    @Test
    void prodRequiresDbPasswordAndInternalKey() {
        MockEnvironment prod = env("prod");
        assertThatThrownBy(() -> new StartupConfigurationValidator(prod).validate()).hasMessageContaining("DB_PASSWORD");

        prod.setProperty("spring.datasource.password", randomBase64Key()); // her çalıştırmada üretilen sentetik değer
        assertThatThrownBy(() -> new StartupConfigurationValidator(prod).validate())
                .hasMessageContaining("INTERNAL_SERVICE_KEY");

        prod.setProperty("app.security.internal-service-key", STRONG_SHARED);
        assertThatCode(() -> new StartupConfigurationValidator(prod).validate()).doesNotThrowAnyException();
    }

    @Test
    void placeholderDbPasswordIsRejectedInAnyProfile() {
        MockEnvironment dev = env("dev");
        dev.setProperty("spring.datasource.password", "change-me-strong-password");
        assertThatThrownBy(() -> new StartupConfigurationValidator(dev).validate())
                .hasMessageContaining("DB_PASSWORD")
                .satisfies(ex -> assertThat(ex.getMessage()).doesNotContain("change-me-strong-password"));
    }

    @Test
    void prodCannotBeCombinedWithDevOrTest() {
        assertThatThrownBy(() -> new StartupConfigurationValidator(env("prod", "dev")).validate())
                .hasMessageContaining("prod");
    }

    @Test
    void devWithoutOptionalSecretsStarts() {
        assertThatCode(() -> new StartupConfigurationValidator(env("dev")).validate()).doesNotThrowAnyException();
    }

    @Test
    void dataEncryptionKeyIsRequiredAndValidated() {
        assertThatThrownBy(() -> new SensitiveDataCipher("")).hasMessageContaining("DATA_ENCRYPTION_KEY");
        assertThatThrownBy(() -> new SensitiveDataCipher("replace_with_base64_32_bytes"))
                .hasMessageContaining("DATA_ENCRYPTION_KEY");
        assertThatThrownBy(() -> new SensitiveDataCipher(Base64.getEncoder().encodeToString(new byte[16])))
                .hasMessageContaining("DATA_ENCRYPTION_KEY");
        assertThatCode(() -> new SensitiveDataCipher(randomBase64Key())).doesNotThrowAnyException();
    }
}
