package com.okulservisi.backend.serviceplan.dto.request;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalTime;
import java.util.List;

/** docs/API.md §33 {@code POST /api/trips/bulk-update} — en az bir değişiklik alanı. */
public record TripBulkUpdateRequest(
        @NotEmpty(message = "tripIds boş olamaz.")
        @Size(max = 200, message = "En fazla 200 sefer seçilebilir.") List<@NotNull Long> tripIds,
        Long vehicleId,
        Long driverId,
        Long hostessId,
        Boolean removeHostess,
        LocalTime plannedStartTime) {
}
