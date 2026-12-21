package com.okulservisi.backend.attendance.dto.request;

import jakarta.validation.constraints.NotNull;
import java.time.Instant;

/**
 * docs/API.md "10. Biniş/İniş/Devamsızlık": {@code POST .../dropoffs { studentId, clientEventId?, recordedAt? }}.
 * {@code clientEventId}/{@code recordedAt} Sprint 10 bağlantısız yoklama alanlarıdır (§30).
 */
public record DropoffRequest(
        @NotNull(message = "studentId zorunludur.") Long studentId,
        String clientEventId,
        Instant recordedAt) {

    public DropoffRequest(Long studentId) {
        this(studentId, null, null);
    }
}
