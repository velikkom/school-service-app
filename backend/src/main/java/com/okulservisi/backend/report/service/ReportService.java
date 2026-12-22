package com.okulservisi.backend.report.service;

import com.okulservisi.backend.report.dto.response.AttendanceReportResponse;
import com.okulservisi.backend.report.dto.response.CollectionsReportResponse;
import com.okulservisi.backend.report.dto.response.DailySummaryResponse;
import com.okulservisi.backend.report.dto.response.MonthlySummaryResponse;
import com.okulservisi.backend.report.dto.response.OccupancyReportResponse;
import com.okulservisi.backend.report.dto.response.PunctualityReportResponse;
import com.okulservisi.backend.report.dto.response.ReceivablesReportResponse;
import java.time.LocalDate;

/**
 * docs/API.md "14. Dashboard / Rapor" ve §31 "Yönetici raporları" (bkz. docs/RBAC_MATRIX.md:
 * {@code /api/reports/**} SADECE ADMIN).
 */
public interface ReportService {

    DailySummaryResponse dailySummary(LocalDate businessDate);

    CollectionsReportResponse collections(LocalDate from, LocalDate to);

    ReceivablesReportResponse receivables();

    /** §31 öğrenci bazında devam raporu; geçersiz aralık → 400. */
    AttendanceReportResponse attendance(LocalDate from, LocalDate to, Long schoolId, Long routeId);

    /** §31 sefer dakikliği raporu; geçersiz aralık → 400. */
    PunctualityReportResponse punctuality(LocalDate from, LocalDate to, Long routeId, Long driverId);

    /** §31 araç doluluğu raporu; geçersiz aralık → 400. */
    OccupancyReportResponse occupancy(LocalDate from, LocalDate to, Long routeId);

    /** §31 aylık özet ({@code month} = "YYYY-MM"); geçersiz/eksik ay → 400. */
    MonthlySummaryResponse monthlySummary(String month);
}
