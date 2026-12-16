package com.okulservisi.backend.route.dto.request;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;

/** 2026-12-14: {@code POST /api/assignments/bulk} — seçilen öğrencileri güzergâha (yönü güzergâhtan) ev durağıyla atar. */
public record AssignmentBulkRequest(
        @NotEmpty(message = "En az bir öğrenci seçilmelidir.") @Size(max = 500, message = "Tek seferde en fazla 500 öğrenci.")
        List<Long> studentIds,
        @NotNull(message = "routeId zorunludur.") Long routeId,
        @NotNull(message = "validFrom zorunludur.") LocalDate validFrom) {
}
