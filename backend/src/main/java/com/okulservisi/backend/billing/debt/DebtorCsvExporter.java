package com.okulservisi.backend.billing.debt;

import com.okulservisi.backend.billing.dto.response.DebtorListResponse;
import com.okulservisi.backend.report.csv.CsvBuilder;
import java.time.format.DateTimeFormatter;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/**
 * docs/API.md §32 borçlu listesi CSV'si (§31 CSV kuralları, {@link CsvBuilder}): başlık
 * {@code Öğrenci ID;Öğrenci;Okul;Veliler;Telefon;Bakiye;Geciken tutar;Ödenmemiş dönemler;En eski dönem;Gecikme (gün);
 * Son hatırlatma}. Ad/telefon/dönem gibi serbest metinler {@code text()} (formül enjeksiyonu korumalı), tutar ve gün
 * {@code number()}. Birden çok veli/telefon/dönem ", " ile birleştirilir; son hatırlatma {@code dd.MM.yyyy HH:mm}
 * (Europe/Istanbul).
 */
@Component
public class DebtorCsvExporter {

    private static final DateTimeFormatter DATE_TIME =
            DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(StudentDebtService.ZONE);

    public byte[] export(DebtorListResponse list) {
        CsvBuilder csv = new CsvBuilder().header("Öğrenci ID", "Öğrenci", "Okul", "Veliler", "Telefon", "Bakiye",
                "Geciken tutar", "Ödenmemiş dönemler", "En eski dönem", "Gecikme (gün)", "Son hatırlatma");
        for (DebtorListResponse.Row row : list.rows()) {
            String parentNames = row.parents().stream().map(DebtorListResponse.ParentContact::fullName)
                    .collect(Collectors.joining(", "));
            String phones = row.parents().stream().map(DebtorListResponse.ParentContact::phone).map(DebtorCsvExporter::spacedPhone)
                    .filter(phone -> phone != null && !phone.isBlank()).distinct().collect(Collectors.joining(", "));
            csv.number(row.studentId()).text(row.fullName()).text(row.schoolName()).text(parentNames).text(phones)
                    .number(row.balance().setScale(2, java.math.RoundingMode.HALF_UP))
                    .number(row.overdueAmount().setScale(2, java.math.RoundingMode.HALF_UP))
                    .text(String.join(", ", row.unpaidPeriods())).text(row.oldestUnpaidPeriod())
                    .number(row.daysOverdue())
                    .text(row.lastReminderAt() == null ? null : DATE_TIME.format(row.lastReminderAt()))
                    .endRow();
        }
        return csv.toBytes();
    }

    /**
     * 05321234567 → "0532 123 45 67": boşluklu yazım Excel'in hücreyi sayıya çevirip baştaki 0'ı silmesini önler.
     * Beklenen biçimde olmayan değer olduğu gibi döner.
     */
    static String spacedPhone(String phone) {
        if (phone == null || !phone.matches("0\\d{10}")) {
            return phone;
        }
        return phone.substring(0, 4) + " " + phone.substring(4, 7) + " " + phone.substring(7, 9) + " " + phone.substring(9);
    }
}
