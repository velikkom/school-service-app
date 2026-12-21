package com.okulservisi.backend.attendance.dto.request;

import jakarta.validation.constraints.NotNull;
import java.time.Instant;

/**
 * docs/API.md "10. Biniş/İniş/Devamsızlık": {@code POST .../boardings { studentId, clientEventId?, recordedAt? }}.
 * {@code clientEventId}/{@code recordedAt} Sprint 10 bağlantısız yoklama alanlarıdır (§30); verilmezse davranış
 * eskisiyle aynıdır.
 */
public record BoardingRequest(
        @NotNull(message = "studentId zorunludur.") Long studentId,
        String clientEventId,
        Instant recordedAt) {

    public BoardingRequest(Long studentId) {
        this(studentId, null, null);
    }
}
