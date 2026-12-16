package com.okulservisi.backend.common.validation;

import java.util.regex.Pattern;

/**
 * Türkiye telefon numarası kuralı için tek kaynak (cep ve sabit hat). Baştaki {@code 0} veya {@code +90}
 * hariç numara 10 hanedir. Girişte boşluk, tire, nokta ve parantez kabul edilir; {@code +90}, {@code 0090},
 * {@code 90} veya {@code 0} önekli ya da öneksiz yazılabilir. Saklanan biçim {@code 0XXXXXXXXXX}'tir
 * (ör. {@code 05321234567}); gösterim biçimi {@code 0 532 123 45 67} istemci tarafında üretilir.
 */
public final class TrPhone {

    public static final String MESSAGE =
            "Telefon numarası 0 veya +90 hariç 10 hane olmalıdır (ör. 0 5XX XXX XX XX).";

    private static final Pattern SEPARATORS = Pattern.compile("[\\s\\-.()]");
    private static final Pattern NATIONAL = Pattern.compile("[1-9]\\d{9}");

    private TrPhone() {
    }

    /** @return 10 haneli ulusal numara (önek yok) ya da kural dışıysa {@code null} */
    static String nationalDigits(String raw) {
        if (raw == null) {
            return null;
        }
        String s = SEPARATORS.matcher(raw.trim()).replaceAll("");
        if (s.startsWith("+90")) {
            s = s.substring(3);
        } else if (s.startsWith("0090")) {
            s = s.substring(4);
        } else if (s.length() == 12 && s.startsWith("90")) {
            s = s.substring(2);
        } else if (s.length() == 11 && s.startsWith("0")) {
            s = s.substring(1);
        }
        return NATIONAL.matcher(s).matches() ? s : null;
    }

    /** Boş/null değer geçerlidir (isteğe bağlı alanlar); dolu değer 10 hane kuralına uymalıdır. */
    public static boolean isValid(String raw) {
        return raw == null || raw.isBlank() || nationalDigits(raw) != null;
    }

    /**
     * Saklama biçimine çevirir: boş → {@code null}, geçerli → {@code 0XXXXXXXXXX}. Bean Validation'dan
     * geçmiş değerle çağrılır; yine de kural dışı bir değer gelirse {@link IllegalArgumentException} atar.
     */
    public static String normalize(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String national = nationalDigits(raw);
        if (national == null) {
            throw new IllegalArgumentException(MESSAGE);
        }
        return "0" + national;
    }
}
