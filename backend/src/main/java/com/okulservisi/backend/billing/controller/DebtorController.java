package com.okulservisi.backend.billing.controller;

import com.okulservisi.backend.billing.api.BillingApiPaths;
import com.okulservisi.backend.billing.debt.DebtorCsvExporter;
import com.okulservisi.backend.billing.debt.DebtorService;
import com.okulservisi.backend.billing.debt.PaymentReminderService;
import com.okulservisi.backend.billing.dto.request.DebtorReminderRequest;
import com.okulservisi.backend.billing.dto.response.DebtorListResponse;
import com.okulservisi.backend.billing.dto.response.DebtorReminderResponse;
import com.okulservisi.backend.common.exception.BadRequestException;
import com.okulservisi.backend.security.annotation.AdminOnly;
import jakarta.validation.Valid;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * docs/API.md §32 "Ödeme hatırlatmaları ve borçlu listesi". {@code /api/billing/**} altındaki diğer uçlardan farklı
 * olarak SADECE ADMIN'e açıktır (docs/RBAC_MATRIX.md; PARENT/STUDENT/DRIVER/HOSTESS → 403). Sorgu parametreleri metin
 * olarak alınıp burada çözülür; geçersiz sayı → 400.
 */
@RestController
@RequestMapping(BillingApiPaths.BASE)
@AdminOnly
@RequiredArgsConstructor
public class DebtorController {

    private static final MediaType CSV_UTF8 = new MediaType("text", "csv", StandardCharsets.UTF_8);

    private final DebtorService debtorService;
    private final DebtorCsvExporter debtorCsvExporter;
    private final PaymentReminderService paymentReminderService;

    /** {@code GET /api/billing/debtors?minDaysOverdue?&schoolId?&q?&format?}; {@code format=csv} → {@code borclu-veliler-<YYYY-MM-DD>.csv}. */
    @GetMapping(BillingApiPaths.DEBTORS)
    public ResponseEntity<?> debtors(
            @RequestParam(required = false) String minDaysOverdue,
            @RequestParam(required = false) String schoolId,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String format) {
        boolean csv = isCsv(format);
        Long school = parseLong(schoolId, "schoolId");
        Long minDays = parseLong(minDaysOverdue, "minDaysOverdue");
        if (minDays != null && (minDays < 0 || minDays > 100_000)) {
            throw new BadRequestException("minDaysOverdue 0 ile 100000 arasında olmalıdır.");
        }
        DebtorListResponse list = debtorService.list(minDays == null ? null : minDays.intValue(), school, q);
        if (!csv) {
            return ResponseEntity.ok(list);
        }
        String fileName = "borclu-veliler-" + list.asOf() + ".csv";
        // ReportController ile aynı: ASCII dosya adı, filename= ve RFC 6266/5987 filename*= birlikte.
        return ResponseEntity.ok()
                .contentType(CSV_UTF8)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"" + fileName + "\"; filename*=UTF-8''" + fileName)
                .body(debtorCsvExporter.export(list));
    }

    /** {@code POST /api/billing/debtors/reminders} {@code { studentIds }} — her durumda 200 (atlananlar {@code skipped}'te). */
    @PostMapping(BillingApiPaths.DEBTOR_REMINDERS)
    public DebtorReminderResponse sendReminders(@Valid @RequestBody DebtorReminderRequest request) {
        return paymentReminderService.sendManual(request.studentIds());
    }

    /** §31 ile aynı: yok/boş/"json" → JSON, "csv" → CSV (büyük/küçük harf duyarsız), diğerleri → 400. */
    private static boolean isCsv(String format) {
        if (format == null || format.isBlank()) {
            return false;
        }
        String normalized = format.trim().toLowerCase(Locale.ROOT);
        if ("csv".equals(normalized)) {
            return true;
        }
        if ("json".equals(normalized)) {
            return false;
        }
        throw new BadRequestException("Bilinmeyen format: yalnızca 'csv' veya 'json' kullanılabilir.");
    }

    private static Long parseLong(String raw, String name) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return Long.valueOf(raw.trim());
        } catch (NumberFormatException ex) {
            throw new BadRequestException(name + " geçerli bir sayı olmalıdır.");
        }
    }
}
