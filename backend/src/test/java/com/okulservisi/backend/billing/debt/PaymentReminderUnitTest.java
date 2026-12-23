package com.okulservisi.backend.billing.debt;

import static org.assertj.core.api.Assertions.assertThat;

import com.okulservisi.backend.billing.dto.response.DebtorListResponse;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * docs/API.md §32 — saf yardımcıların birim testleri: bildirim metinleri/anahtarları ({@link PaymentReminderLabels}),
 * CSV dışa aktarımı ({@link DebtorCsvExporter}, telefon {@code 0532 123 45 67}) ve Türkçe arama katlaması
 * ({@link DebtorService#fold}).
 */
class PaymentReminderUnitTest {

    // ------------------------------------------------------------------ metinler

    @Test
    void labels_periodAndDayMonth_turkishMonths() {
        String[] expected = {"Ocak", "Şubat", "Mart", "Nisan", "Mayıs", "Haziran", "Temmuz", "Ağustos", "Eylül", "Ekim",
            "Kasım", "Aralık"};
        for (int m = 1; m <= 12; m++) {
            assertThat(PaymentReminderLabels.period(String.format("2026-%02d", m))).isEqualTo(expected[m - 1] + " 2026");
            assertThat(PaymentReminderLabels.dayMonth(LocalDate.of(2026, m, 5))).isEqualTo("5 " + expected[m - 1]);
        }
        assertThat(PaymentReminderLabels.period("bozuk")).isEqualTo("bozuk");
    }

    @Test
    void labels_exactTexts() {
        assertThat(PaymentReminderLabels.DUE_TITLE).isEqualTo("Servis ücreti hatırlatması");
        assertThat(PaymentReminderLabels.LATE_TITLE).isEqualTo("Ödeme gecikti");
        // Sprint 13 B5: elle hatırlatma otomatik "yaklaşan" hatırlatmadan ayrı başlık taşır.
        assertThat(PaymentReminderLabels.MANUAL_TITLE).isEqualTo("Ödeme hatırlatması");
        assertThat(PaymentReminderLabels.MANUAL_TITLE).isNotEqualTo(PaymentReminderLabels.DUE_TITLE);
        assertThat(PaymentReminderLabels.dueBody("Ali Yılmaz", "2026-12", LocalDate.of(2026, 12, 15)))
                .isEqualTo("Ali Yılmaz için Aralık 2026 servis ücretinin son ödeme günü 15 Aralık.");
        assertThat(PaymentReminderLabels.lateBody("Ali Yılmaz", "2026-11"))
                .isEqualTo("Ali Yılmaz için Kasım 2026 servis ücretinin son ödeme günü geçti. "
                        + "Ödeme yaptıysanız bu mesajı dikkate almayın.");
        assertThat(PaymentReminderLabels.manualBody("Ali Yılmaz"))
                .isEqualTo("Ali Yılmaz için ödenmemiş servis ücretiniz bulunuyor. Ayrıntılar Ödemeler sayfasında.");
    }

    @Test
    void labels_keys() {
        assertThat(PaymentReminderLabels.dueKey(7L, "2026-12")).isEqualTo("pay-due:7:2026-12");
        assertThat(PaymentReminderLabels.lateKey(7L, "2026-11")).isEqualTo("pay-late:7:2026-11");
        assertThat(PaymentReminderLabels.manualKey(7L, LocalDate.of(2026, 1, 5))).isEqualTo("pay-manual:7:2026-01-05");
    }

    // ------------------------------------------------------------------ arama katlaması

    @Test
    void fold_turkishCaseAndDotlessI() {
        assertThat(DebtorService.fold("IŞIK")).isEqualTo(DebtorService.fold("ışık"));
        assertThat(DebtorService.fold("Işık")).isEqualTo("işik");
        assertThat(DebtorService.fold("İPEK")).isEqualTo("ipek");
        assertThat(DebtorService.fold("ipek")).isEqualTo("ipek");
        assertThat(DebtorService.fold("Çağrı Öztürk")).isEqualTo("çağri öztürk");
    }

    // ------------------------------------------------------------------ CSV

    @Test
    void spacedPhone_formatsOnlyElevenDigitLeadingZero() {
        assertThat(DebtorCsvExporter.spacedPhone("05321234567")).isEqualTo("0532 123 45 67");
        assertThat(DebtorCsvExporter.spacedPhone("02121234567")).isEqualTo("0212 123 45 67");
        assertThat(DebtorCsvExporter.spacedPhone("5321234567")).isEqualTo("5321234567");
        assertThat(DebtorCsvExporter.spacedPhone("+905321234567")).isEqualTo("+905321234567");
        assertThat(DebtorCsvExporter.spacedPhone(null)).isNull();
    }

    @Test
    void csv_headerRowsDecimalCommaPhonesAndBom() {
        DebtorListResponse list = new DebtorListResponse(LocalDate.of(2026, 12, 23), 10,
                new DebtorListResponse.Totals(2, new BigDecimal("2750.50"), new BigDecimal("1000.00")),
                List.of(
                        new DebtorListResponse.Row(11L, "Ali Yılmaz", "Atatürk İlkokulu",
                                List.of(new DebtorListResponse.ParentContact(1L, "Ayşe Yılmaz", "05321234567"),
                                        new DebtorListResponse.ParentContact(2L, "Mehmet Yılmaz", "05321234567"),
                                        new DebtorListResponse.ParentContact(3L, "Telefonsuz Veli", null)),
                                new BigDecimal("1750.5"), new BigDecimal("1000"), List.of("2026-11", "2026-12"),
                                "2026-11", LocalDate.of(2026, 11, 10), 43,
                                Instant.parse("2026-12-22T07:05:00Z")),
                        new DebtorListResponse.Row(12L, "=Formül", null, List.of(), new BigDecimal("1000.00"),
                                BigDecimal.ZERO, List.of("2026-12"), "2026-12", LocalDate.of(2026, 12, 10), null, null)));

        byte[] bytes = new DebtorCsvExporter().export(list);

        assertThat(Arrays.copyOf(bytes, 3)).containsExactly(0xEF, 0xBB, 0xBF);
        String csv = new String(bytes, 3, bytes.length - 3, StandardCharsets.UTF_8);
        String[] lines = csv.split("\r\n", -1);
        assertThat(lines[0]).isEqualTo("Öğrenci ID;Öğrenci;Okul;Veliler;Telefon;Bakiye;Geciken tutar;"
                + "Ödenmemiş dönemler;En eski dönem;Gecikme (gün);Son hatırlatma");
        // Aynı telefon bir kez; boş telefon atlanır; virgüllü metinler tırnaklanır; son hatırlatma İstanbul saati.
        assertThat(lines[1]).isEqualTo("11;Ali Yılmaz;Atatürk İlkokulu;\"Ayşe Yılmaz, Mehmet Yılmaz, Telefonsuz Veli\";"
                + "0532 123 45 67;1750,50;1000,00;\"2026-11, 2026-12\";2026-11;43;22.12.2026 10:05");
        // Formül enjeksiyonu korunur; null alanlar boş hücre.
        assertThat(lines[2]).isEqualTo("12;'=Formül;;;;1000,00;0,00;2026-12;2026-12;;");
        assertThat(lines).hasSize(4);
        assertThat(lines[3]).isEmpty();
    }
}
