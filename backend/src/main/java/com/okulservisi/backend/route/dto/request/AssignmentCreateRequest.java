package com.okulservisi.backend.route.dto.request;

import com.okulservisi.backend.route.entity.RouteDirection;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;

/** docs/API.md "8. Öğrenci atamaları": {@code { studentId, routeId, stopId?, direction, validFrom, validTo? }}.
 * V20: {@code stopId} boşsa öğrencinin ev durağı (adresinden) kullanılır; dolu ise güzergâhtaki ortak bir durak seçilir. */
public record AssignmentCreateRequest(
        @NotNull(message = "studentId zorunludur.") Long studentId,
        @NotNull(message = "routeId zorunludur.") Long routeId,
        Long stopId,
        @NotNull(message = "direction zorunludur.") RouteDirection direction,
        @NotNull(message = "validFrom zorunludur.") LocalDate validFrom,
        LocalDate validTo) {
}
