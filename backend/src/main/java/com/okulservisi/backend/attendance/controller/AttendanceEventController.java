package com.okulservisi.backend.attendance.controller;

import com.okulservisi.backend.attendance.api.AttendanceApiPaths;
import com.okulservisi.backend.attendance.dto.request.AbsenceRequest;
import com.okulservisi.backend.attendance.dto.request.AttendanceSubmission;
import com.okulservisi.backend.attendance.dto.response.AttendanceRecordResult;
import com.okulservisi.backend.attendance.entity.AttendanceEventType;
import com.okulservisi.backend.common.exception.ConflictException;
import java.util.Optional;
import java.util.function.Supplier;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import com.okulservisi.backend.attendance.dto.response.AttendanceEventResponse;
import com.okulservisi.backend.attendance.dto.request.BoardingRequest;
import com.okulservisi.backend.attendance.dto.request.DropoffRequest;
import com.okulservisi.backend.attendance.entity.AttendanceEvent;
import com.okulservisi.backend.attendance.mapper.AttendanceEventMapper;
import com.okulservisi.backend.attendance.service.AttendanceEventService;
import com.okulservisi.backend.auth.security.AuthenticatedUser;
import com.okulservisi.backend.security.annotation.AdminDriverOrHostess;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * docs/API.md "10. Biniş/İniş/Devamsızlık" (bkz. docs/RBAC_MATRIX.md). PARENT/STUDENT bu
 * endpoint'lere erişemez (RBAC_MATRIX: ❌) — {@code @PreAuthorize} ile reddedilir.
 */
@RestController
@RequestMapping(AttendanceApiPaths.TRIP_ATTENDANCE_EVENTS_BASE)
@AdminDriverOrHostess
@RequiredArgsConstructor
public class AttendanceEventController {

    private final AttendanceEventService attendanceEventService;
    private final AttendanceEventMapper attendanceEventMapper;

    @PostMapping(AttendanceApiPaths.BOARDINGS)
    public ResponseEntity<AttendanceEventResponse> boarding(@PathVariable Long tripId,
            @Valid @RequestBody BoardingRequest request, @AuthenticationPrincipal AuthenticatedUser principal) {
        AttendanceSubmission submission = AttendanceSubmission.of(request.clientEventId(), request.recordedAt());
        return respond(tripId, request.studentId(), AttendanceEventType.BOARDING, submission, principal,
                () -> attendanceEventService.recordBoarding(tripId, request.studentId(), submission, principal));
    }

    @PostMapping(AttendanceApiPaths.DROPOFFS)
    public ResponseEntity<AttendanceEventResponse> dropoff(@PathVariable Long tripId,
            @Valid @RequestBody DropoffRequest request, @AuthenticationPrincipal AuthenticatedUser principal) {
        AttendanceSubmission submission = AttendanceSubmission.of(request.clientEventId(), request.recordedAt());
        return respond(tripId, request.studentId(), AttendanceEventType.DROPOFF, submission, principal,
                () -> attendanceEventService.recordDropoff(tripId, request.studentId(), submission, principal));
    }

    @PostMapping(AttendanceApiPaths.ABSENCES)
    public ResponseEntity<AttendanceEventResponse> absence(@PathVariable Long tripId,
            @Valid @RequestBody AbsenceRequest request, @AuthenticationPrincipal AuthenticatedUser principal) {
        AttendanceSubmission submission = AttendanceSubmission.of(request.clientEventId(), request.recordedAt());
        return respond(tripId, request.studentId(), AttendanceEventType.ABSENCE, submission, principal,
                () -> attendanceEventService.recordAbsence(tripId, request.studentId(), request.reason(), submission,
                        principal));
    }

    /**
     * §10: {@code clientEventId} yoksa yanıt eskisi gibi {@code 200}. §30: {@code clientEventId} ile ilk yazım
     * {@code 201}, idempotent tekrar {@code 200}. Aynı kimlikle eşzamanlı iki gönderimde yazımı kaybeden istek
     * (tekil indeks/serileştirme çakışması) transaction dışında kazanan kaydı arar ve onu {@code 200} ile döndürür;
     * bulamazsa asıl {@code 409} hatası korunur.
     */
    private ResponseEntity<AttendanceEventResponse> respond(Long tripId, Long studentId, AttendanceEventType type,
            AttendanceSubmission submission, AuthenticatedUser principal, Supplier<AttendanceRecordResult> write) {
        AttendanceRecordResult result;
        try {
            result = write.get();
        } catch (ConflictException | ConcurrencyFailureException | DataIntegrityViolationException ex) {
            if (submission.clientEventId() == null) {
                throw ex;
            }
            Optional<AttendanceEvent> winner = attendanceEventService.findReplay(tripId, studentId, type, submission,
                    principal);
            if (winner.isEmpty()) {
                throw ex;
            }
            result = new AttendanceRecordResult(winner.get(), false);
        }
        AttendanceEventResponse body = attendanceEventMapper.toResponse(result.event());
        if (submission.clientEventId() != null && result.created()) {
            return ResponseEntity.status(HttpStatus.CREATED).body(body);
        }
        return ResponseEntity.ok(body);
    }
}
