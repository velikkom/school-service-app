package com.okulservisi.backend.serviceplan.dto.response;

import com.okulservisi.backend.route.entity.RouteDirection;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

/** docs/API.md §33 {@code ServicePlanResponse}. */
public record ServicePlanResponse(
        Long id,
        Long routeId,
        String routeName,
        RouteDirection direction,
        LocalTime targetTime,
        Long vehicleId,
        String vehiclePlate,
        Long driverId,
        String driverFullName,
        Long hostessId,
        String hostessFullName,
        LocalTime plannedStartTime,
        List<DayOfWeek> weekdays,
        LocalDate validFrom,
        LocalDate validTo,
        Integer version) {
}
