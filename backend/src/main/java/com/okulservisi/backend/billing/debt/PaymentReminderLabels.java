package com.okulservisi.backend.billing.debt;

import java.time.LocalDate;
import java.time.YearMonth;

/**
 * docs/API.md §32 — ödeme hatırlatması metinleri (Türkçe ay adları). Metinlerde tutar ve adres YOKTUR (telefon kilit
 * ekranında görünür); yalnız öğrenci adı ve dönem/gün.
 */
public final class PaymentReminderLabels {

    private static final String[] MONTHS = {"Ocak", "Şubat", "Mart", "Nisan", "Mayıs", "Haziran", "Temmuz",
        "Ağustos", "Eylül", "Ekim", "Kasım", "Aralık"};

    public static final String DUE_TITLE = "Servis ücreti hatırlatması";
    public static final String LATE_TITLE = "Ödeme gecikti";
    public static final String MANUAL_TITLE = "Servis ücreti hatırlatması";

    private PaymentReminderLabels() {
    }

    /** "2026-12" → "Aralık 2026" (bozuk dönem olduğu gibi döner). */
    public static String period(String period) {
        try {
            YearMonth ym = YearMonth.parse(period);
            return MONTHS[ym.getMonthValue() - 1] + " " + ym.getYear();
        } catch (RuntimeException ex) {
            return period;
        }
    }

    /** 2026-12-15 → "15 Aralık". */
    public static String dayMonth(LocalDate date) {
        return date.getDayOfMonth() + " " + MONTHS[date.getMonthValue() - 1];
    }

    /** "Ali Yılmaz için Aralık 2026 servis ücretinin son ödeme günü 15 Aralık." */
    public static String dueBody(String studentName, String period, LocalDate dueDate) {
        return studentName + " için " + period(period) + " servis ücretinin son ödeme günü " + dayMonth(dueDate) + ".";
    }

    /** "Ali Yılmaz için Aralık 2026 servis ücretinin son ödeme günü geçti. Ödeme yaptıysanız bu mesajı dikkate almayın." */
    public static String lateBody(String studentName, String period) {
        return studentName + " için " + period(period)
                + " servis ücretinin son ödeme günü geçti. Ödeme yaptıysanız bu mesajı dikkate almayın.";
    }

    /** "Ali Yılmaz için ödenmemiş servis ücretiniz bulunuyor. Ayrıntılar Ödemeler sayfasında." */
    public static String manualBody(String studentName) {
        return studentName + " için ödenmemiş servis ücretiniz bulunuyor. Ayrıntılar Ödemeler sayfasında.";
    }

    public static String dueKey(Long studentId, String period) {
        return "pay-due:" + studentId + ":" + period;
    }

    public static String lateKey(Long studentId, String period) {
        return "pay-late:" + studentId + ":" + period;
    }

    public static String manualKey(Long studentId, LocalDate date) {
        return "pay-manual:" + studentId + ":" + date;
    }
}
