package com.okulservisi.backend.common.validation;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * Yeni belirlenen parolalar için tek kural kaynağı (bkz. docs/SECURITY.md "Parola politikası"). Mevcut
 * kullanıcıların girişi bu kurala tabi DEĞİLDİR; yalnızca kayıt doğrulama, parola sıfırlama, parola
 * değiştirme, ADMIN'in belirlediği parola ve bootstrap admin parolası denetlenir.
 *
 * <p>Kurallar (NIST SP 800-63B ile uyumlu, karakter sınıfı zorunluluğu yok):
 * <ul>
 *   <li>En az {@value #MIN_CHARS} karakter (Unicode kod noktası).</li>
 *   <li>UTF-8 olarak en fazla {@value #MAX_UTF8_BYTES} bayt: BCrypt 72 bayttan sonrasını yok sayar, bu
 *       yüzden karakter sayısı yerine bayt sınırı ayrıca kontrol edilir (Türkçe karakterler 2 bayttır).</li>
 *   <li>Yaygın/sızmış parola listesinde olmamalı, tek karakterin tekrarı olmamalı.</li>
 * </ul>
 */
public final class PasswordPolicy {

    public static final int MIN_CHARS = 10;
    public static final int MAX_UTF8_BYTES = 72;

    /** Kısa, yerel yaygın parola listesi (küçük harfe çevrilerek karşılaştırılır). */
    private static final Set<String> COMMON = Set.of(
            "1234567890", "12345678910", "0123456789", "1234512345", "1111111111", "123456789a",
            "qwertyuiop", "qwerty1234", "qwerty123456", "password12", "password123", "password1!",
            "passw0rd123", "parola1234", "parola12345", "sifre12345", "şifre12345", "sifre123456",
            "abcdefghij", "abc1234567", "iloveyou12", "welcome123", "admin12345", "administrator",
            "letmein123", "changeme123", "trustno1234", "football12", "galatasaray", "fenerbahce",
            "besiktas1903", "1907fenerbahce", "1905galatasaray", "asdfghjkl1", "zxcvbnm123",
            "okulservisi", "okulservisi1", "servisflow1", "servisflow123");

    private PasswordPolicy() {
    }

    /** @return ihlal varsa kullanıcıya gösterilebilecek Türkçe mesaj; yoksa boş */
    public static Optional<String> violation(String password) {
        if (password == null || password.isEmpty()) {
            return Optional.of("Şifre zorunludur.");
        }
        int chars = password.codePointCount(0, password.length());
        if (chars < MIN_CHARS) {
            return Optional.of("Şifre en az " + MIN_CHARS + " karakter olmalıdır.");
        }
        if (password.getBytes(StandardCharsets.UTF_8).length > MAX_UTF8_BYTES) {
            return Optional.of("Şifre en fazla " + MAX_UTF8_BYTES + " bayt olabilir (Türkçe karakterler 2 bayt sayılır).");
        }
        if (password.codePoints().distinct().count() == 1) {
            return Optional.of("Şifre tek bir karakterin tekrarından oluşamaz.");
        }
        if (COMMON.contains(password.toLowerCase(Locale.ROOT)) || COMMON.contains(password.toLowerCase(Locale.forLanguageTag("tr")))) {
            return Optional.of("Bu şifre çok yaygın, lütfen daha güçlü bir şifre seçin.");
        }
        return Optional.empty();
    }

    public static boolean isAcceptable(String password) {
        return violation(password).isEmpty();
    }
}
