package com.okulservisi.backend.serviceplan.dto.response;

import com.okulservisi.backend.route.entity.RouteDirection;
import com.okulservisi.backend.trip.entity.TripStatus;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

/** §33 {@code GET /api/service-plans/calendar?month=YYYY-MM}. */
public record ServicePlanCalendarResponse(String month, List<Day> days, List<RouteRow> routes) {

    public record Day(LocalDate date, DayOfWeek weekday, Holiday holiday) {
    }

    public record Holiday(Long id, String name) {
    }

    public record RouteRow(Long routeId, String routeName, RouteDirection direction, LocalTime targetTime,
            List<Cell> cells) {
    }

    public enum Kind { TRIP, PROJECTED, NONE }

    public record Cell(LocalDate date, Kind kind, Long tripId, TripStatus status, LocalTime plannedStartTime,
            String vehiclePlate, String driverFullName, String hostessFullName, Long servicePlanId,
            Boolean manuallyModified) {
    }
}
