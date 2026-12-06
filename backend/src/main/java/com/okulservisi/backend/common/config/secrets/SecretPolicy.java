package com.okulservisi.backend.common.config.secrets;

import java.util.Base64;
import java.util.List;
import java.util.Locale;

/**
 * Yapılandırma sırları için ortak kurallar (bkz. docs/SECURITY.md "Sırlar ve başlangıç kontrolleri").
 * Repoda yayımlanan örnek değerler ve bilinen zayıf kalıplar hiçbir profilde kabul edilmez; böylece
 * {@code .env.example} değiştirilmeden kopyalanırsa uygulama açılışta durur (fail-fast).
 */
public final class SecretPolicy {

    /** Repodaki örnek dosyalarda yer alan ya da yer almış değerlerin bilinen parçaları (küçük harf). */
    private static final List<String> PLACEHOLDER_MARKERS = List.of(
            "replace_with",
            "replace-with",
            "change-me",
            "changeme",
            "change_me",
            "dev-only-insecure",
            "your-secret",
            "your_secret",
            "placeholder",
            "example-secret");

    /** HS256 için önerilen asgari anahtar boyutu (RFC 7518 §3.2). */
    public static final int MIN_KEY_BYTES = 32;
    /** Rastgele bir 32 baytlık anahtarda farklı bayt sayısı pratikte 20'nin üzerindedir. */
    private static final int MIN_DISTINCT_BYTES = 12;

    private SecretPolicy() {
    }

    public static boolean isPlaceholder(String value) {
        if (value == null) {
            return false;
        }
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        return PLACEHOLDER_MARKERS.stream().anyMatch(normalized::contains);
    }

    /**
     * Base64 (standart alfabe) kodlu, çözüldüğünde en az {@value #MIN_KEY_BYTES} bayt ve düşük
     * entropili olmayan bir anahtar ister. Hata mesajları değeri ASLA içermez.
     *
     * @return çözülmüş anahtar baytları
     * @throws IllegalStateException kurallardan biri sağlanmazsa
     */
    public static byte[] requireBase64Key(String name, String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(name + " tanımlı değil. Uygulama güvenlik nedeniyle başlatılamıyor.");
        }
        if (isPlaceholder(value)) {
            throw new IllegalStateException(name + " örnek/yer tutucu bir değer içeriyor. Rastgele bir değer üretin "
                    + "(bkz. README \"Sırları üretme\"). Uygulama güvenlik nedeniyle başlatılamıyor.");
        }
        byte[] decoded;
        try {
            decoded = Base64.getDecoder().decode(value.trim());
        } catch (IllegalArgumentException ex) {
            throw new IllegalStateException(name + " Base64 olarak çözülemedi. En az " + MIN_KEY_BYTES
                    + " baytlık rastgele değeri Base64 ile kodlayın. Uygulama güvenlik nedeniyle başlatılamıyor.");
        }
        if (decoded.length < MIN_KEY_BYTES) {
            throw new IllegalStateException(name + " çözüldüğünde en az " + MIN_KEY_BYTES + " bayt olmalıdır, mevcut: "
                    + decoded.length + " bayt. Uygulama güvenlik nedeniyle başlatılamıyor.");
        }
        if (distinctBytes(decoded) < MIN_DISTINCT_BYTES) {
            throw new IllegalStateException(name + " düşük entropili görünüyor (tekrarlayan baytlar). Rastgele bir "
                    + "değer üretin. Uygulama güvenlik nedeniyle başlatılamıyor.");
        }
        return decoded;
    }

    /**
     * Base64 zorunlu olmayan paylaşılan sırlar (ör. INTERNAL_SERVICE_KEY) için: yer tutucu olmayan ve
     * en az {@code minLength} karakter uzunluğunda bir değer ister.
     */
    public static void requireStrongSharedSecret(String name, String value, int minLength) {
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(name + " tanımlı değil. Uygulama güvenlik nedeniyle başlatılamıyor.");
        }
        if (isPlaceholder(value)) {
            throw new IllegalStateException(name + " örnek/yer tutucu bir değer içeriyor. Uygulama güvenlik nedeniyle başlatılamıyor.");
        }
        if (value.length() < minLength) {
            throw new IllegalStateException(name + " en az " + minLength + " karakter olmalıdır. Uygulama güvenlik nedeniyle başlatılamıyor.");
        }
        if (value.chars().distinct().count() < MIN_DISTINCT_BYTES) {
            throw new IllegalStateException(name + " düşük entropili görünüyor. Uygulama güvenlik nedeniyle başlatılamıyor.");
        }
    }

    private static int distinctBytes(byte[] bytes) {
        boolean[] seen = new boolean[256];
        int count = 0;
        for (byte b : bytes) {
            int i = b & 0xFF;
            if (!seen[i]) {
                seen[i] = true;
                count++;
            }
        }
        return count;
    }
}
