package com.okulservisi.backend.report.dto.response;

import com.okulservisi.backend.route.entity.RouteDirection;
import java.time.LocalDate;
import java.util.List;

/**
 * docs/API.md §31 — {@code GET /api/reports/occupancy?from=&to=&routeId?}. {@code trips} = aralıktaki gerçekleşen
 * sefer sayısı; gerçekleşen sefer yoksa {@code avgBoarded}/{@code maxBoarded} {@code null}.
 */
public record OccupancyReportResponse(LocalDate from, LocalDate to, List<RouteRow> routes) {

    public record RouteRow(Long routeId, String routeName, RouteDirection direction, long assigned,
            Integer capacity, Integer loadPercent, long trips, Double avgBoarded, Integer maxBoarded) {
    }
}
