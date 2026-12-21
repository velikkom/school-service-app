package com.okulservisi.backend.attendance.dto.response;

import com.okulservisi.backend.attendance.entity.AttendanceEvent;

/**
 * docs/API.md §30 (Sprint 10): yoklama yazımının sonucu. {@code created=false} → aynı {@code clientEventId} ile
 * daha önce yazılmış kayıt döndü (idempotent tekrar; yeni satır ve bildirim yok).
 */
public record AttendanceRecordResult(AttendanceEvent event, boolean created) {
}
