package com.okulservisi.backend.route.dto.request;

import com.okulservisi.backend.route.entity.RouteDirection;
import java.time.LocalDate;

/** Kısmi güncelleme (PATCH, ADMIN). {@code studentId} değiştirilemez (yeni atama oluşturulmalıdır). */
public record AssignmentUpdateRequest(
        Long routeId,
        Long stopId,
        RouteDirection direction,
        LocalDate validFrom,
        LocalDate validTo,
        /** V20: {@code true} → öğrenci (seçili/yeni) güzergâhta ev durağına alınır; {@code stopId} yok sayılır. */
        Boolean useHomeStop) {

    public AssignmentUpdateRequest(Long routeId, Long stopId, RouteDirection direction, LocalDate validFrom,
            LocalDate validTo) {
        this(routeId, stopId, direction, validFrom, validTo, null);
    }
}
