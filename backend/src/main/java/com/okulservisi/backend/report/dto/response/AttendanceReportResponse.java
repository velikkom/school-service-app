package com.okulservisi.backend.report.dto.response;

import java.time.LocalDate;
import java.util.List;

/**
 * docs/API.md §31 — {@code GET /api/reports/attendance?from=&to=&schoolId?&routeId?}. Öğrenci bazında devam.
 * {@code totals.trips} = satırlardaki {@code trips} toplamı (öğrenci-sefer sayısı), böylece
 * {@code boarded + absent + noRecord = trips} ve {@code attendanceRate = boarded / trips}. Oranlar JSON sayısıdır
 * (para değil; global BigDecimal → "0.00" string kuralına girmesin diye {@code Double}).
 */
public record AttendanceReportResponse(LocalDate from, LocalDate to, Totals totals, List<Row> rows) {

    public record Totals(long students, long trips, long boarded, long absent, long noRecord,
            Double attendanceRate) {
    }

    /** {@code absenceRate} = {@code absent / trips}, 0–1, 4 basamak. */
    public record Row(Long studentId, String fullName, String schoolName, List<String> routeNames, long trips,
            long boarded, long absent, long noRecord, Double absenceRate) {
    }
}
