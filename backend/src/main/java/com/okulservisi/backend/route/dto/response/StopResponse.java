package com.okulservisi.backend.route.dto.response;

import com.okulservisi.backend.route.entity.StopKind;
import java.time.LocalTime;
import java.util.List;

/** V20: {@code kind} (HOME/MANUAL), {@code addressText} (ev durağının adresi) ve durağın bugün aktif
 * öğrencileri ({@code students}; yalnızca liste uç noktasında dolu, diğerlerinde boş liste). */
public record StopResponse(Long id, Long routeId, String name, Integer sequenceNo, LocalTime plannedTime,
        StopKind kind, String addressText, List<StopStudentResponse> students,
        Double latitude, Double longitude, String note) {
    // Koordinatlar Double: global BigDecimal serileştiricisi parasal (2 hane) biçimlendirir.

    public record StopStudentResponse(Long studentId, String fullName) {
    }
}
