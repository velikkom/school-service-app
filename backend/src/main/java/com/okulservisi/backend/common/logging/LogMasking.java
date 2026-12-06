package com.okulservisi.backend.common.logging;

import java.util.regex.Pattern;

/**
 * Loglara kişisel veri yazmamak için yardımcılar (bkz. docs/SECURITY.md "Loglama"). Tanı için
 * kullanıcı id'si, kısıt adı ve SQLSTATE gibi kişisel olmayan tanımlayıcılar tercih edilir.
 */
public final class LogMasking {

    private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");
    /** PostgreSQL ayrıntısı: "Key (tc_no)=(12345678901) already exists." gibi değer içeren parçalar. */
    private static final Pattern PG_KEY_DETAIL = Pattern.compile("\\(([^()]*)\\)=\\(([^()]*)\\)");
    private static final Pattern LONG_DIGITS = Pattern.compile("\\d{10,}");

    private LogMasking() {
    }

    /** "ayse.yilmaz@ornek.com" -> "a***@o***" ; boş/null için "-" */
    public static String maskEmail(String email) {
        if (email == null || email.isBlank()) {
            return "-";
        }
        int at = email.indexOf('@');
        if (at <= 0 || at == email.length() - 1) {
            return "***";
        }
        return email.charAt(0) + "***@" + email.charAt(at + 1) + "***";
    }

    /** Serbest metinden e-posta, PostgreSQL anahtar değerleri ve uzun sayı dizilerini (T.C. no vb.) çıkarır. */
    public static String sanitize(String message) {
        if (message == null) {
            return null;
        }
        String out = PG_KEY_DETAIL.matcher(message).replaceAll("($1)=(***)");
        out = EMAIL.matcher(out).replaceAll("***@***");
        return LONG_DIGITS.matcher(out).replaceAll("***");
    }
}
