package com.okulservisi.backend.serviceplan.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;

/** docs/API.md §33 {@code POST /api/service-holidays} — aralıktaki her gün için bir kayıt (en çok 60 gün). */
public record ServiceHolidayCreateRequest(
        @NotNull(message = "from zorunludur.") LocalDate from,
        LocalDate to,
        @NotBlank(message = "Tatil adı zorunludur.")
        @Size(max = 100, message = "Tatil adı en fazla 100 karakter olabilir.") String name) {
}
