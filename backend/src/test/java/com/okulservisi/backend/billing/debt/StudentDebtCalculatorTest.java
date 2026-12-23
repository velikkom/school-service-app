package com.okulservisi.backend.billing.debt;

import static org.assertj.core.api.Assertions.assertThat;

import com.okulservisi.backend.billing.debt.StudentDebtCalculator.StudentDebt;
import com.okulservisi.backend.billing.debt.StudentDebtCalculator.UnpaidPeriod;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * docs/API.md §32 "Borç hesabı (tek kural, her yerde aynı)" — {@link StudentDebtCalculator} saf birim testleri
 * (Spring/DB/saat yok). FIFO dağıtımı, son ödeme günü sınırı (son gün gecikme değildir), {@code daysOverdue},
 * {@code paymentDueDay = null} davranışı.
 */
class StudentDebtCalculatorTest {

    private static final Long SID = 42L;

    private static BigDecimal d(String v) {
        return new BigDecimal(v);
    }

    private static Map<String, BigDecimal> charges(String... periodAmountPairs) {
        Map<String, BigDecimal> map = new LinkedHashMap<>();
        for (int i = 0; i < periodAmountPairs.length; i += 2) {
            map.put(periodAmountPairs[i], d(periodAmountPairs[i + 1]));
        }
        return map;
    }

    @Test
    void noPayments_everyPeriodUnpaid_inChronologicalOrder_evenIfInputUnordered() {
        // Girdi sırası karışık: hesaplayıcı dönemleri artan sırada işlemeli.
        StudentDebt debt = StudentDebtCalculator.compute(SID,
                charges("2026-12", "1000.00", "2026-10", "1000.00", "2026-11", "1000.00"),
                BigDecimal.ZERO, null, LocalDate.of(2026, 12, 23));

        assertThat(debt.studentId()).isEqualTo(SID);
        assertThat(debt.balance()).isEqualByComparingTo("3000.00");
        assertThat(debt.unpaidPeriods()).extracting(UnpaidPeriod::period)
                .containsExactly("2026-10", "2026-11", "2026-12");
        assertThat(debt.unpaidPeriods()).extracting(UnpaidPeriod::remaining)
                .usingElementComparator(BigDecimal::compareTo)
                .containsExactly(d("1000.00"), d("1000.00"), d("1000.00"));
        assertThat(debt.oldestUnpaidPeriod()).isEqualTo("2026-10");
        assertThat(debt.hasDebt()).isTrue();
    }

    @Test
    void partialPayment_coversOldestFirst_leavesRemainderOnFirstNotFullyCoveredPeriod() {
        // 1500 ödeme: Ekim (1000) tamamen, Kasım'dan 500 → Kasım kalan 500, Aralık 1000.
        StudentDebt debt = StudentDebtCalculator.compute(SID,
                charges("2026-10", "1000.00", "2026-11", "1000.00", "2026-12", "1000.00"),
                d("1500.00"), null, LocalDate.of(2026, 12, 23));

        assertThat(debt.balance()).isEqualByComparingTo("1500.00");
        assertThat(debt.unpaidPeriods()).extracting(UnpaidPeriod::period).containsExactly("2026-11", "2026-12");
        assertThat(debt.unpaidPeriods().get(0).remaining()).isEqualByComparingTo("500.00");
        assertThat(debt.unpaidPeriods().get(1).remaining()).isEqualByComparingTo("1000.00");
        assertThat(debt.oldestUnpaidPeriod()).isEqualTo("2026-11");
    }

    @Test
    void paymentExactlyCoveringPeriods_leavesNoPartialZeroRow() {
        StudentDebt debt = StudentDebtCalculator.compute(SID,
                charges("2026-10", "750.50", "2026-11", "800.00"),
                d("750.50"), null, LocalDate.of(2026, 12, 23));

        assertThat(debt.unpaidPeriods()).extracting(UnpaidPeriod::period).containsExactly("2026-11");
        assertThat(debt.unpaidPeriods().get(0).remaining()).isEqualByComparingTo("800.00");
    }

    @Test
    void fullPayment_noDebt_noUnpaidPeriods() {
        StudentDebt debt = StudentDebtCalculator.compute(SID,
                charges("2026-10", "1000.00", "2026-11", "1000.00"), d("2000.00"), 10,
                LocalDate.of(2026, 12, 23));

        assertThat(debt.balance()).isEqualByComparingTo("0");
        assertThat(debt.hasDebt()).isFalse();
        assertThat(debt.unpaidPeriods()).isEmpty();
        assertThat(debt.oldestUnpaidPeriod()).isNull();
        assertThat(debt.oldestUnpaidDueDate()).isNull();
        assertThat(debt.overdueAmount()).isEqualByComparingTo("0");
        assertThat(debt.daysOverdue()).isZero();
    }

    @Test
    void overpayment_negativeBalance_noUnpaid_noNegativeRemainders() {
        StudentDebt debt = StudentDebtCalculator.compute(SID,
                charges("2026-10", "1000.00"), d("1300.00"), 5, LocalDate.of(2026, 12, 23));

        assertThat(debt.balance()).isEqualByComparingTo("-300.00");
        assertThat(debt.hasDebt()).isFalse();
        assertThat(debt.unpaidPeriods()).isEmpty();
        assertThat(debt.overdueAmount()).isEqualByComparingTo("0");
        assertThat(debt.daysOverdue()).isZero();
    }

    @Test
    void nullPayments_treatedAsZero() {
        StudentDebt debt = StudentDebtCalculator.compute(SID, charges("2026-10", "100.00"), null, null,
                LocalDate.of(2026, 12, 23));

        assertThat(debt.balance()).isEqualByComparingTo("100.00");
        assertThat(debt.unpaidPeriods()).hasSize(1);
    }

    @Test
    void noCharges_zeroBalance() {
        StudentDebt debt = StudentDebtCalculator.compute(SID, Map.of(), BigDecimal.ZERO, 10,
                LocalDate.of(2026, 12, 23));

        assertThat(debt.balance()).isEqualByComparingTo("0");
        assertThat(debt.hasDebt()).isFalse();
        assertThat(debt.unpaidPeriods()).isEmpty();
        assertThat(debt.daysOverdue()).isZero();
    }

    @Test
    void aggregatedSamePeriodAmount_isTreatedAsOneChargeOfThatPeriod() {
        // DB'de (student_id, period) tekil (V8 uq_monthly_charge_student_period); sorgu SUM ile tek değer verir.
        StudentDebt debt = StudentDebtCalculator.compute(SID, charges("2026-11", "1500.00"), d("1000.00"), null,
                LocalDate.of(2026, 12, 23));

        assertThat(debt.unpaidPeriods()).hasSize(1);
        assertThat(debt.unpaidPeriods().get(0).remaining()).isEqualByComparingTo("500.00");
    }

    @Test
    void dueDateItself_isNotOverdue_dayAfterIs() {
        Map<String, BigDecimal> c = charges("2026-12", "1000.00");

        StudentDebt onDueDate = StudentDebtCalculator.compute(SID, c, BigDecimal.ZERO, 10, LocalDate.of(2026, 12, 10));
        assertThat(onDueDate.unpaidPeriods().get(0).dueDate()).isEqualTo(LocalDate.of(2026, 12, 10));
        assertThat(onDueDate.unpaidPeriods().get(0).overdue()).isFalse();
        assertThat(onDueDate.overdueAmount()).isEqualByComparingTo("0");
        assertThat(onDueDate.daysOverdue()).isZero();

        StudentDebt dayAfter = StudentDebtCalculator.compute(SID, c, BigDecimal.ZERO, 10, LocalDate.of(2026, 12, 11));
        assertThat(dayAfter.unpaidPeriods().get(0).overdue()).isTrue();
        assertThat(dayAfter.overdueAmount()).isEqualByComparingTo("1000.00");
        assertThat(dayAfter.daysOverdue()).isEqualTo(1);
    }

    @Test
    void daysOverdue_countsFromOldestOverduePeriod_overdueAmountSumsOnlyOverdueRemainders() {
        // Bugün 2026-12-23, gün 10: Ekim (10.10) ve Kasım (10.11) ve Aralık (10.12) gecikmiş; Ocak değil.
        // 1200 ödeme → Ekim tamamen (1000), Kasım'dan 200 → Kasım kalan 800.
        StudentDebt debt = StudentDebtCalculator.compute(SID,
                charges("2026-10", "1000.00", "2026-11", "1000.00", "2026-12", "1000.00", "2027-01", "1000.00"),
                d("1200.00"), 10, LocalDate.of(2026, 12, 23));

        assertThat(debt.balance()).isEqualByComparingTo("2800.00");
        assertThat(debt.unpaidPeriods()).extracting(UnpaidPeriod::period)
                .containsExactly("2026-11", "2026-12", "2027-01");
        assertThat(debt.unpaidPeriods()).extracting(UnpaidPeriod::overdue).containsExactly(true, true, false);
        // Kasım 800 + Aralık 1000 (Ocak 1000 henüz gecikmedi).
        assertThat(debt.overdueAmount()).isEqualByComparingTo("1800.00");
        // En eski GECİKMİŞ ÖDENMEMİŞ dönem Kasım: 10.11 → 23.12 = 43 gün (Ekim ödendi, sayılmaz).
        assertThat(debt.daysOverdue()).isEqualTo(43);
        assertThat(debt.oldestUnpaidDueDate()).isEqualTo(LocalDate.of(2026, 11, 10));
    }

    @Test
    void unpaidButNotYetDue_daysOverdueZero_notNull() {
        StudentDebt debt = StudentDebtCalculator.compute(SID, charges("2026-12", "1000.00"), BigDecimal.ZERO, 28,
                LocalDate.of(2026, 12, 23));

        assertThat(debt.hasDebt()).isTrue();
        assertThat(debt.overdueAmount()).isEqualByComparingTo("0");
        assertThat(debt.daysOverdue()).isZero();
        assertThat(debt.oldestUnpaidDueDate()).isEqualTo(LocalDate.of(2026, 12, 28));
    }

    @Test
    void dueDayNull_noDueDates_daysOverdueNull_overdueZero() {
        StudentDebt debt = StudentDebtCalculator.compute(SID,
                charges("2025-01", "1000.00", "2026-12", "1000.00"), BigDecimal.ZERO, null,
                LocalDate.of(2026, 12, 23));

        assertThat(debt.balance()).isEqualByComparingTo("2000.00");
        assertThat(debt.unpaidPeriods()).allSatisfy(p -> {
            assertThat(p.dueDate()).isNull();
            assertThat(p.overdue()).isFalse();
        });
        assertThat(debt.overdueAmount()).isEqualByComparingTo("0");
        assertThat(debt.daysOverdue()).isNull();
        assertThat(debt.oldestUnpaidDueDate()).isNull();
    }

    @Test
    void daysOverdue_acrossYearAndLeapFebruary() {
        // 2028 artık yıl: 2028-02-05 → 2028-03-05 = 29 gün.
        StudentDebt leap = StudentDebtCalculator.compute(SID, charges("2028-02", "10.00"), BigDecimal.ZERO, 5,
                LocalDate.of(2028, 3, 5));
        assertThat(leap.daysOverdue()).isEqualTo(29);

        // Yıl geçişi: 2026-12-28 → 2027-01-02 = 5 gün.
        StudentDebt year = StudentDebtCalculator.compute(SID, charges("2026-12", "10.00"), BigDecimal.ZERO, 28,
                LocalDate.of(2027, 1, 2));
        assertThat(year.daysOverdue()).isEqualTo(5);
    }

    @Test
    void dueDate_buildsDateOrNull() {
        assertThat(StudentDebtCalculator.dueDate("2026-02", 28)).isEqualTo(LocalDate.of(2026, 2, 28));
        assertThat(StudentDebtCalculator.dueDate("2026-12", 1)).isEqualTo(LocalDate.of(2026, 12, 1));
        assertThat(StudentDebtCalculator.dueDate("2026-12", null)).isNull();
        assertThat(StudentDebtCalculator.dueDate(null, 10)).isNull();
        assertThat(StudentDebtCalculator.dueDate("bozuk", 10)).isNull();
    }
}
