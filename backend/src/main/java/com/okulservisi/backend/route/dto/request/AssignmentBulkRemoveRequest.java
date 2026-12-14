package com.okulservisi.backend.route.dto.request;

import com.okulservisi.backend.route.entity.RouteDirection;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;

/** 2026-12-14: {@code POST /api/assignments/bulk-remove} — seçilen öğrencilerin bu yöndeki servisi {@code date}'ten itibaren biter. */
public record AssignmentBulkRemoveRequest(
        @NotEmpty(message = "En az bir öğrenci seçilmelidir.") @Size(max = 500, message = "Tek seferde en fazla 500 öğrenci.")
        List<Long> studentIds,
        @NotNull(message = "direction zorunludur.") RouteDirection direction,
        @NotNull(message = "date zorunludur.") LocalDate date) {
}
