package com.okulservisi.backend.common.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.okulservisi.backend.common.crypto.SensitiveDataCipher;
import java.security.SecureRandom;
import java.util.Base64;
import org.junit.jupiter.api.Test;

/** Güvenlik denetimi D-7: alan şifreleme ve kör indeks birim testleri (sentetik değerler). */
class SensitiveDataCipherTest {

    private static String key() {
        byte[] k = new byte[32];
        new SecureRandom().nextBytes(k);
        return Base64.getEncoder().encodeToString(k);
    }

    private final SensitiveDataCipher cipher = new SensitiveDataCipher(key());

    @Test
    void encryptsWithRandomIvAndRoundTrips() {
        String plain = "10000000146";
        String a = cipher.encrypt(plain);
        String b = cipher.encrypt(plain);
        assertThat(a).startsWith(SensitiveDataCipher.PREFIX).doesNotContain(plain).isNotEqualTo(b);
        assertThat(cipher.decrypt(a)).isEqualTo(plain);
        assertThat(cipher.decrypt(b)).isEqualTo(plain);
        assertThat(cipher.encrypt(a)).as("zaten şifreli değer tekrar şifrelenmez").isEqualTo(a);
    }

    @Test
    void legacyPlaintextIsReadAsIs() {
        assertThat(cipher.decrypt("Fıstık alerjisi")).isEqualTo("Fıstık alerjisi");
        assertThat(cipher.decrypt(null)).isNull();
    }

    @Test
    void blindIndexIsDeterministicPerKeyAndNormalized() {
        assertThat(cipher.blindIndex("10000000146")).isEqualTo(cipher.blindIndex(" 10000000146 "));
        assertThat(cipher.blindIndex("10000000146")).isNotEqualTo(cipher.blindIndex("10000000147"));
        assertThat(cipher.blindIndex("10000000146")).hasSize(64).doesNotContain("10000000146");
        assertThat(new SensitiveDataCipher(key()).blindIndex("10000000146"))
                .as("farklı anahtarla farklı indeks").isNotEqualTo(cipher.blindIndex("10000000146"));
        assertThat(cipher.blindIndex(" ")).isNull();
    }

    @Test
    void wrongKeyOrTamperedValueFailsWithoutLeakingValue() {
        String encrypted = cipher.encrypt("10000000146");
        assertThatThrownBy(() -> new SensitiveDataCipher(key()).decrypt(encrypted))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageNotContaining("10000000146");
        String tampered = encrypted.substring(0, encrypted.length() - 4) + "AAAA";
        assertThatThrownBy(() -> cipher.decrypt(tampered)).isInstanceOf(IllegalStateException.class);
    }
}
