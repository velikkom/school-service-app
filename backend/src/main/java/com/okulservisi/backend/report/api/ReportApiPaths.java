package com.okulservisi.backend.report.api;

/** docs/API.md "14. Dashboard / Rapor" ve §31 "Yönetici raporları" — {@code ReportController} mapping sabitleri. */
public final class ReportApiPaths {

    private ReportApiPaths() {
    }

    public static final String BASE = "/api/reports";
    public static final String DAILY_SUMMARY = "/operations/daily-summary";
    public static final String COLLECTIONS = "/finance/collections";
    public static final String RECEIVABLES = "/finance/receivables";
    public static final String ATTENDANCE = "/attendance";
    public static final String PUNCTUALITY = "/punctuality";
    public static final String OCCUPANCY = "/occupancy";
    public static final String MONTHLY_SUMMARY = "/monthly-summary";
}
