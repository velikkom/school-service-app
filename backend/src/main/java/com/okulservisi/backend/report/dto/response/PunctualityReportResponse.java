package com.okulservisi.backend.report.dto.response;

import com.okulservisi.backend.route.entity.RouteDirection;
import com.okulservisi.backend.trip.entity.TripStatus;
import java.time.LocalDate;
import java.util.List;

/**
 * docs/API.md §31 — {@code GET /api/reports/punctuality?from=&to=&routeId?&driverId?}. Saatler yerel "HH:mm".
 * {@code trips} en çok 2000 satırdır; kesildiyse {@code truncated = true} (her zaman alan olarak döner).
 */
public record PunctualityReportResponse(LocalDate from, LocalDate to, Summary summary, List<RouteStat> byRoute,
        List<DriverStat> byDriver, List<TripRow> trips, boolean truncated) {

    public record Summary(long totalTrips, long startedCount, long cancelledCount, long notStartedCount,
            long onTimeCount, long lateCount, Double avgDelayMinutes) {
    }

    public record RouteStat(Long routeId, String routeName, long trips, long started, long cancelled, long onTime,
            long late, Double avgDelayMinutes) {
    }

    public record DriverStat(Long driverId, String driverName, long trips, long started, long cancelled,
            long onTime, long late, Double avgDelayMinutes) {
    }

    public record TripRow(Long tripId, LocalDate businessDate, String routeName, RouteDirection direction,
            String driverName, String plannedStartTime, String startedTime, Integer delayMinutes,
            TripStatus status) {
    }
}
