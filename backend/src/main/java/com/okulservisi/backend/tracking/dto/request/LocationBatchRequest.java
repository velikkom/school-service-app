package com.okulservisi.backend.tracking.dto.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * docs/API.md "16. Konum takibi" (Sprint 5) — {@code POST /api/tracking/trips/{tripId}/locations/batch}
 * {@code { points: [{ lat, lng, recordedAt }] }}. Her öğe tekil uçla ({@link LocationCreateRequest}) aynı
 * kurallarla doğrulanır; 1–100 öğe.
 */
public record LocationBatchRequest(
        @NotEmpty(message = "points en az 1 öğe içermelidir.")
        @Size(max = 100, message = "points en fazla 100 öğe içerebilir.")
        List<@NotNull(message = "points öğesi boş olamaz.") @Valid LocationCreateRequest> points) {
}
