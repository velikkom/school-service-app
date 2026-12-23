package com.okulservisi.backend.billing.debt;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;

/**
 * docs/API.md §32 "Borç hesabı (tek kural, her yerde aynı)" — saf (veritabanı/saat bağımsız) hesaplayıcı. Borçlu
 * listesi, otomatik ve elle hatırlatmalar ve öğrenci ekstresi ({@code GET /api/students/{id}/statement}) bu sınıfı
 * kullanır; kural başka yerde tekrar yazılmaz.
 *
 * <ul>
 *   <li>Bakiye = tahakkuklar − {@code COMPLETED} ödemeler (§13).</li>
 *   <li>Ödemeler tahakkuklara en eski dönemden başlayarak (FIFO) dağıtılır; tamamen karşılanmamış dönemler
 *       "ödenmemiş"tir ve her birinin kalanı ayrı hesaplanır.</li>
 *   <li>Son ödeme tarihi = dönemin {@code paymentDueDay}'i; bugün bu tarihten <b>sonra</b> ise dönem gecikmiştir.</li>
 *   <li>{@code overdueAmount} = gecikmiş dönemlerin kalan toplamı; {@code daysOverdue} = bugün − en eski gecikmiş
 *       dönemin son ödeme tarihi (gecikme yoksa 0; {@code paymentDueDay} {@code null} ise {@code null}).</li>
 * </ul>
 */
public final class StudentDebtCalculator {

    private StudentDebtCalculator() {
    }

    /** Ödenmemiş (kalanı &gt; 0) tek dönem. {@code dueDate} {@code paymentDueDay} yoksa {@code null}. */
    public record UnpaidPeriod(String period, BigDecimal remaining, LocalDate dueDate, boolean overdue) {
    }

    /**
     * Bir öğrencinin borç durumu.
     *
     * @param balance       tahakkuk − tamamlanmış ödeme (negatif olabilir: fazla ödeme)
     * @param unpaidPeriods kalanı &gt; 0 dönemler, en eskiden yeniye
     * @param overdueAmount gecikmiş dönemlerin kalan toplamı (gecikme yoksa / gün ayarı yoksa 0)
     * @param daysOverdue   en eski gecikmiş dönemden bu yana gün; gecikme yoksa 0; gün ayarı yoksa {@code null}
     */
    public record StudentDebt(Long studentId, BigDecimal balance, List<UnpaidPeriod> unpaidPeriods,
            BigDecimal overdueAmount, Integer daysOverdue) {

        public boolean hasDebt() {
            return balance.signum() > 0;
        }

        public String oldestUnpaidPeriod() {
            return unpaidPeriods.isEmpty() ? null : unpaidPeriods.get(0).period();
        }

        public LocalDate oldestUnpaidDueDate() {
            return unpaidPeriods.isEmpty() ? null : unpaidPeriods.get(0).dueDate();
        }
    }

    /**
     * @param chargesByPeriod   dönem ("YYYY-MM") → tahakkuk tutarı (aynı dönemde birden çok satır varsa toplanmış)
     * @param completedPayments {@code COMPLETED} ödemelerin toplamı
     * @param dueDay            {@code institution_settings.payment_due_day} (1–28) veya {@code null}
     * @param today             Europe/Istanbul bugünü
     */
    public static StudentDebt compute(Long studentId, Map<String, BigDecimal> chargesByPeriod,
            BigDecimal completedPayments, Integer dueDay, LocalDate today) {
        SortedMap<String, BigDecimal> charges = new TreeMap<>(chargesByPeriod);
        BigDecimal paid = completedPayments == null ? BigDecimal.ZERO : completedPayments;
        BigDecimal totalCharged = BigDecimal.ZERO;
        for (BigDecimal amount : charges.values()) {
            totalCharged = totalCharged.add(amount);
        }
        BigDecimal balance = totalCharged.subtract(paid);

        BigDecimal remainingPayment = paid;
        BigDecimal overdueAmount = BigDecimal.ZERO;
        LocalDate oldestOverdueDue = null;
        List<UnpaidPeriod> unpaid = new ArrayList<>();
        for (Map.Entry<String, BigDecimal> entry : charges.entrySet()) {
            BigDecimal amount = entry.getValue();
            BigDecimal covered = remainingPayment.min(amount).max(BigDecimal.ZERO);
            remainingPayment = remainingPayment.subtract(covered);
            BigDecimal remaining = amount.subtract(covered);
            if (remaining.signum() <= 0) {
                continue;
            }
            LocalDate due = dueDate(entry.getKey(), dueDay);
            boolean overdue = due != null && today.isAfter(due);
            if (overdue) {
                overdueAmount = overdueAmount.add(remaining);
                if (oldestOverdueDue == null) {
                    oldestOverdueDue = due;
                }
            }
            unpaid.add(new UnpaidPeriod(entry.getKey(), remaining, due, overdue));
        }
        Integer daysOverdue = dueDay == null ? null
                : oldestOverdueDue == null ? 0 : (int) ChronoUnit.DAYS.between(oldestOverdueDue, today);
        return new StudentDebt(studentId, balance, List.copyOf(unpaid), overdueAmount, daysOverdue);
    }

    /** Dönemin son ödeme tarihi ({@code YYYY-MM-<gün>}); gün ayarı yoksa veya dönem biçimi bozuksa {@code null}. */
    public static LocalDate dueDate(String period, Integer dueDay) {
        if (dueDay == null || period == null) {
            return null;
        }
        try {
            return YearMonth.parse(period).atDay(dueDay);
        } catch (RuntimeException ex) {
            return null;
        }
    }
}
