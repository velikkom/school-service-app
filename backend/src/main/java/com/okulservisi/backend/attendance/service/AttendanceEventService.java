package com.okulservisi.backend.attendance.service;

import com.okulservisi.backend.attendance.dto.request.AttendanceSubmission;
import com.okulservisi.backend.attendance.dto.response.AttendanceRecordResult;
import com.okulservisi.backend.attendance.dto.response.TripRosterEntryResponse;
import com.okulservisi.backend.attendance.entity.AttendanceEventType;
import com.okulservisi.backend.attendance.entity.AttendanceEvent;
import com.okulservisi.backend.auth.security.AuthenticatedUser;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * docs/API.md "10. Biniş/İniş/Devamsızlık" (bkz. docs/RBAC_MATRIX.md, docs/DATABASE_DESIGN.md "Sefer
 * / Yoklama"). Yetki: ADMIN her zaman; DRIVER/HOSTESS SADECE kendi atandığı sefer için.
 */
public interface AttendanceEventService {

    /**
     * Sprint 10 (§30): {@code submission} bağlantısız alanları taşır ({@link AttendanceSubmission#NONE} → §10
     * davranışı birebir). Aynı {@code clientEventId} ile yazılmış kayıt varsa yeni satır yazılmaz.
     */
    AttendanceRecordResult recordBoarding(Long tripId, Long studentId, AttendanceSubmission submission,
            AuthenticatedUser principal);

    AttendanceRecordResult recordDropoff(Long tripId, Long studentId, AttendanceSubmission submission,
            AuthenticatedUser principal);

    AttendanceRecordResult recordAbsence(Long tripId, Long studentId, String reason, AttendanceSubmission submission,
            AuthenticatedUser principal);

    /**
     * Sprint 10 (§30): eşzamanlı aynı {@code clientEventId} gönderiminde yazım çakışmayla düştükten sonra (ayrı
     * transaction'da) kazanan kaydı arar. Sefer + öğrenci + tür eşleşmiyorsa boş döner. Personel sefere atanmış
     * değilse 404.
     */
    Optional<AttendanceEvent> findReplay(Long tripId, Long studentId, AttendanceEventType type,
            AttendanceSubmission submission, AuthenticatedUser principal);

    List<AttendanceEvent> getStudentAttendance(Long studentId, Instant from, Instant to, AuthenticatedUser principal);

    List<TripRosterEntryResponse> getRoster(Long tripId, AuthenticatedUser principal);
}
