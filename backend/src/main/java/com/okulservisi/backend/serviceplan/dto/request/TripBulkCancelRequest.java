package com.okulservisi.backend.serviceplan.dto.request;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

/** docs/API.md §33 {@code POST /api/trips/bulk-cancel}. */
public record TripBulkCancelRequest(
        @NotEmpty(message = "tripIds boş olamaz.")
        @Size(max = 200, message = "En fazla 200 sefer seçilebilir.") List<@NotNull Long> tripIds,
        @Size(max = 500, message = "Gerekçe en fazla 500 karakter olabilir.") String reason) {
}
