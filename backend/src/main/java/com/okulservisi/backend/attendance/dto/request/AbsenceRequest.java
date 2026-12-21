package com.okulservisi.backend.attendance.dto.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;

/**
 * docs/API.md "10. Biniş/İniş/Devamsızlık": {@code POST .../absences { studentId, reason?, clientEventId?,
 * recordedAt? }}. {@code clientEventId}/{@code recordedAt} Sprint 10 bağlantısız yoklama alanlarıdır (§30).
 */
public record AbsenceRequest(
        @NotNull(message = "studentId zorunludur.") Long studentId,
        @Size(max = 255, message = "reason en fazla 255 karakter olabilir.") String reason,
        String clientEventId,
        Instant recordedAt) {

    public AbsenceRequest(Long studentId, String reason) {
        this(studentId, reason, null, null);
    }
}
