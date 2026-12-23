package com.okulservisi.backend.serviceplan.dto.request;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

/** docs/API.md §33 {@code POST /api/service-plans}. */
public record ServicePlanCreateRequest(
        @NotNull(message = "routeId zorunludur.") Long routeId,
        @NotNull(message = "vehicleId zorunludur.") Long vehicleId,
        @NotNull(message = "driverId zorunludur.") Long driverId,
        Long hostessId,
        LocalTime plannedStartTime,
        @NotEmpty(message = "En az bir hafta günü seçilmelidir.") List<DayOfWeek> weekdays,
        @NotNull(message = "validFrom zorunludur.") LocalDate validFrom,
        LocalDate validTo) {
}
