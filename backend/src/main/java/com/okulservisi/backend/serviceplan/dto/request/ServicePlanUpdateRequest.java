package com.okulservisi.backend.serviceplan.dto.request;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

/**
 * docs/API.md §33 {@code PATCH /api/service-plans/{id}}: {@code null} alan = değişmez; {@code removeHostess: true}
 * hostesi kaldırır, {@code clearValidTo: true} bitiş tarihini kaldırır. {@code routeId} değiştirilemez (farklıysa
 * {@code 400}).
 */
public record ServicePlanUpdateRequest(
        Long routeId,
        Long vehicleId,
        Long driverId,
        Long hostessId,
        Boolean removeHostess,
        LocalTime plannedStartTime,
        List<DayOfWeek> weekdays,
        LocalDate validFrom,
        LocalDate validTo,
        Boolean clearValidTo) {
}
