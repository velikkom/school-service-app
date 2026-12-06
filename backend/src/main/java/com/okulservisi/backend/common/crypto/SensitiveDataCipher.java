package com.okulservisi.backend.common.crypto;

import com.okulservisi.backend.common.config.secrets.SecretPolicy;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Hassas kişisel veri alanları için uygulama katmanı şifreleme (güvenlik denetimi D-7).
 *
 * <ul>
 *   <li>Şifreleme: AES-256-GCM, her değer için rastgele 96 bit IV; çıktı {@code enc:v1:<base64(iv||ct||tag)>}.</li>
 *   <li>Kör indeks: HMAC-SHA256 (hex). Tekillik kontrolü ve eşitlik araması bunun üzerinden yapılır.</li>
 *   <li>Anahtarlar tek bir {@code DATA_ENCRYPTION_KEY} (Base64, ≥32 bayt) değerinden HMAC ile ayrı amaçlar
 *       için türetilir. Anahtar yoksa/zayıfsa uygulama açılmaz.</li>
 * </ul>
 * Önek taşımayan değerler eski (V17 öncesi) düz metin kabul edilip olduğu gibi döner; böylece geçiş
 * sırasında okuma bozulmaz.
 */
@Component
public class SensitiveDataCipher {

    public static final String PREFIX = "enc:v1:";
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;

    private final SecretKeySpec encryptionKey;
    private final SecretKeySpec indexKey;
    private final SecureRandom random = new SecureRandom();

    public SensitiveDataCipher(@Value("${app.security.data-encryption-key:}") String masterKeyBase64) {
        byte[] master = SecretPolicy.requireBase64Key("DATA_ENCRYPTION_KEY", masterKeyBase64);
        this.encryptionKey = new SecretKeySpec(derive(master, "ssp-field-encryption-v1"), "AES");
        this.indexKey = new SecretKeySpec(derive(master, "ssp-blind-index-v1"), "HmacSHA256");
    }

    public String encrypt(String plain) {
        if (plain == null || isEncrypted(plain)) {
            return plain;
        }
        try {
            byte[] iv = new byte[IV_BYTES];
            random.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, encryptionKey, new GCMParameterSpec(TAG_BITS, iv));
            byte[] ct = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            return PREFIX + Base64.getEncoder().encodeToString(ByteBuffer.allocate(iv.length + ct.length).put(iv).put(ct).array());
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Alan şifrelenemedi.", ex);
        }
    }

    public String decrypt(String stored) {
        if (stored == null || !isEncrypted(stored)) {
            return stored;
        }
        try {
            byte[] all = Base64.getDecoder().decode(stored.substring(PREFIX.length()));
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, encryptionKey, new GCMParameterSpec(TAG_BITS, all, 0, IV_BYTES));
            return new String(cipher.doFinal(all, IV_BYTES, all.length - IV_BYTES), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException ex) {
            // Değer loga yazılmaz; yanlış anahtar veya bozulmuş veri.
            throw new IllegalStateException("Şifreli alan çözülemedi (DATA_ENCRYPTION_KEY yanlış olabilir).", ex);
        }
    }

    /** Normalleştirilmiş (boşluksuz) değerin kör indeksi; null/boş için null. */
    public String blindIndex(String plain) {
        if (plain == null || plain.isBlank()) {
            return null;
        }
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(indexKey);
            return HexFormat.of().formatHex(mac.doFinal(plain.trim().getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Kör indeks hesaplanamadı.", ex);
        }
    }

    public static boolean isEncrypted(String value) {
        return value != null && value.startsWith(PREFIX);
    }

    private static byte[] derive(byte[] master, String purpose) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(master, "HmacSHA256"));
            return mac.doFinal(purpose.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Anahtar türetilemedi.", ex);
        }
    }
}
