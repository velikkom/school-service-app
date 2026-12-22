package com.okulservisi.backend.report.controller;

import com.okulservisi.backend.common.exception.BadRequestException;
import com.okulservisi.backend.report.api.ReportApiPaths;
import com.okulservisi.backend.report.csv.ReportCsvExporter;
import com.okulservisi.backend.report.dto.response.AttendanceReportResponse;
import com.okulservisi.backend.report.dto.response.CollectionsReportResponse;
import com.okulservisi.backend.report.dto.response.DailySummaryResponse;
import com.okulservisi.backend.report.dto.response.MonthlySummaryResponse;
import com.okulservisi.backend.report.dto.response.OccupancyReportResponse;
import com.okulservisi.backend.report.dto.response.PunctualityReportResponse;
import com.okulservisi.backend.report.dto.response.ReceivablesReportResponse;
import com.okulservisi.backend.report.service.ReportService;
import com.okulservisi.backend.security.annotation.AdminOnly;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Locale;
import java.util.function.Function;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** docs/API.md "14. Dashboard / Rapor" ve §31 "Yönetici raporları" (bkz. docs/RBAC_MATRIX.md: SADECE ADMIN). */
@RestController
@RequestMapping(ReportApiPaths.BASE)
@AdminOnly
@RequiredArgsConstructor
public class ReportController {

    private static final MediaType CSV_UTF8 = new MediaType("text", "csv", StandardCharsets.UTF_8);

    private final ReportService reportService;
    private final ReportCsvExporter csvExporter;

    /**
     * NOT: {@code date}/{@code from}/{@code to} BİLEREK {@code required = false} — eksik parametre
     * durumunda Spring'in fırlattığı {@code MissingServletRequestParameterException}
     * {@code GlobalExceptionHandler}'da YAKALANMIYOR (yanlışlıkla 500'e düşerdi); bunun yerine
     * parametreler opsiyonel kabul edilip {@code ReportService} kendi anlamlı 400 mesajını üretir
     * (bkz. {@code BadRequestException} — tutarlı hata gövdesi için).
     */
    @GetMapping(ReportApiPaths.DAILY_SUMMARY)
    public DailySummaryResponse dailySummary(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return reportService.dailySummary(date);
    }

    @GetMapping(ReportApiPaths.COLLECTIONS)
    public CollectionsReportResponse collections(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return reportService.collections(from, to);
    }

    @GetMapping(ReportApiPaths.RECEIVABLES)
    public ReceivablesReportResponse receivables() {
        return reportService.receivables();
    }

    /**
     * §31 öğrenci bazında devam raporu. {@code format=csv} → {@code rapor-devam-<from>_<to>.csv}. Tarih
     * parametreleri {@code required = false}: eksikse servis anlamlı bir 400 mesajı üretir (yukarıdaki not).
     */
    @GetMapping(ReportApiPaths.ATTENDANCE)
    public ResponseEntity<?> attendance(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) Long schoolId,
            @RequestParam(required = false) Long routeId,
            @RequestParam(required = false) String format) {
        boolean csv = isCsv(format);
        AttendanceReportResponse report = reportService.attendance(from, to, schoolId, routeId);
        return respond(csv, report, csvExporter::attendance, "rapor-devam-" + from + "_" + to + ".csv");
    }

    /** §31 sefer dakikliği raporu. {@code format=csv} → {@code rapor-dakiklik-<from>_<to>.csv} (sefer satırları). */
    @GetMapping(ReportApiPaths.PUNCTUALITY)
    public ResponseEntity<?> punctuality(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) Long routeId,
            @RequestParam(required = false) Long driverId,
            @RequestParam(required = false) String format) {
        boolean csv = isCsv(format);
        PunctualityReportResponse report = reportService.punctuality(from, to, routeId, driverId);
        return respond(csv, report, csvExporter::punctuality, "rapor-dakiklik-" + from + "_" + to + ".csv");
    }

    /** §31 araç doluluğu raporu. {@code format=csv} → {@code rapor-doluluk-<from>_<to>.csv} (güzergâh satırları). */
    @GetMapping(ReportApiPaths.OCCUPANCY)
    public ResponseEntity<?> occupancy(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) Long routeId,
            @RequestParam(required = false) String format) {
        boolean csv = isCsv(format);
        OccupancyReportResponse report = reportService.occupancy(from, to, routeId);
        return respond(csv, report, csvExporter::occupancy, "rapor-doluluk-" + from + "_" + to + ".csv");
    }

    /** §31 aylık özet. {@code format=csv} → {@code rapor-aylik-<YYYY-MM>.csv} ("Bölüm;Kalem;Değer"). */
    @GetMapping(ReportApiPaths.MONTHLY_SUMMARY)
    public ResponseEntity<?> monthlySummary(
            @RequestParam(required = false) String month,
            @RequestParam(required = false) String format) {
        boolean csv = isCsv(format);
        MonthlySummaryResponse report = reportService.monthlySummary(month);
        return respond(csv, report, csvExporter::monthlySummary, "rapor-aylik-" + report.month() + ".csv");
    }

    /** §31: {@code format} yok/boş/"json" → JSON, "csv" → CSV (büyük/küçük harf duyarsız), diğerleri → 400. */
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

    private static <T> ResponseEntity<?> respond(boolean csv, T report, Function<T, byte[]> exporter,
            String fileName) {
        if (!csv) {
            return ResponseEntity.ok(report);
        }
        // Dosya adları ASCII'dir; eski istemciler için filename=, RFC 6266/5987 için filename*= birlikte verilir.
        return ResponseEntity.ok()
                .contentType(CSV_UTF8)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"" + fileName + "\"; filename*=UTF-8''" + fileName)
                .body(exporter.apply(report));
    }
}
