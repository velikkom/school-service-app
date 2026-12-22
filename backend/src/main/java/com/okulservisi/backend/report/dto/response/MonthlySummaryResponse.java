package com.okulservisi.backend.report.dto.response;

import java.math.BigDecimal;
import java.util.List;

/** docs/API.md §31 — {@code GET /api/reports/monthly-summary?month=YYYY-MM}. Tutarlar (finance) para string'i, 2 ondalık;
 * oran/ortalama alanları JSON sayısı. */
public record MonthlySummaryResponse(String month, Operations operations, Finance finance,
        List<AttendanceReportResponse.Row> topAbsentees) {

    public record Operations(long totalTrips, long completed, long cancelled, long onTime, long late,
            Double avgDelayMinutes, long boarded, long absent, Double attendanceRate) {
    }

    public record Finance(BigDecimal charged, BigDecimal collected,
            List<CollectionsReportResponse.MethodAmount> byMethod, BigDecimal receivableTotal) {
    }
}
