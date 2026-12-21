package com.okulservisi.backend.attendance.dto.response;

import com.okulservisi.backend.attendance.entity.AttendanceEventType;
import java.time.Instant;
import java.util.UUID;

public record AttendanceEventResponse(
        Long id,
        Long tripId,
        Long studentId,
        AttendanceEventType eventType,
        Instant recordedAt,
        Long recordedByUserId,
        String reason,
        boolean correction,
        /** docs/API.md §30 (Sprint 10): istemcinin verdiği kimlik; yoksa {@code null}. */
        UUID clientEventId) {
}
