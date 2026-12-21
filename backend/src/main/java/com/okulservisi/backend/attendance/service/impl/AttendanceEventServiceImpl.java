package com.okulservisi.backend.attendance.service.impl;

import com.okulservisi.backend.attendance.dto.request.AttendanceSubmission;
import com.okulservisi.backend.attendance.dto.response.AbsenceNoticeSummary;
import com.okulservisi.backend.attendance.dto.response.AttendanceRecordResult;
import com.okulservisi.backend.attendance.dto.response.TripRosterEntryResponse;
import com.okulservisi.backend.attendance.entity.AbsenceNoticeStatus;
import com.okulservisi.backend.attendance.entity.AttendanceCorrectionRequest;
import com.okulservisi.backend.attendance.entity.CorrectionStatus;
import com.okulservisi.backend.attendance.entity.TripAbsenceNotice;
import com.okulservisi.backend.attendance.repository.AttendanceCorrectionRequestRepository;
import com.okulservisi.backend.attendance.repository.TripAbsenceNoticeRepository;
import com.okulservisi.backend.attendance.service.AttendanceStatusResolver;
import com.okulservisi.backend.attendance.entity.AttendanceEvent;
import com.okulservisi.backend.attendance.entity.AttendanceEventType;
import com.okulservisi.backend.attendance.repository.AttendanceEventRepository;
import com.okulservisi.backend.attendance.repository.AttendanceEventSpecifications;
import com.okulservisi.backend.attendance.service.AttendanceEventService;
import com.okulservisi.backend.auth.security.AuthenticatedUser;
import com.okulservisi.backend.common.exception.BadRequestException;
import com.okulservisi.backend.common.exception.ConflictException;
import com.okulservisi.backend.common.exception.NotFoundException;
import com.okulservisi.backend.notification.entity.NotificationCategory;
import com.okulservisi.backend.notification.service.NotificationLinks;
import com.okulservisi.backend.notification.service.OperationalNotificationService;
import com.okulservisi.backend.route.entity.RouteDirection;
import com.okulservisi.backend.trip.policy.TripAudienceResolver;
import com.okulservisi.backend.trip.service.TripLabels;
import com.okulservisi.backend.route.entity.StudentRouteAssignment;
import com.okulservisi.backend.route.repository.StudentRouteAssignmentRepository;
import com.okulservisi.backend.student.entity.Student;
import com.okulservisi.backend.student.policy.StudentAccessGuard;
import com.okulservisi.backend.student.repository.StudentRepository;
import com.okulservisi.backend.trip.entity.Trip;
import com.okulservisi.backend.trip.entity.TripStatus;
import com.okulservisi.backend.trip.policy.TripAccessGuard;
import com.okulservisi.backend.trip.repository.TripRepository;
import com.okulservisi.backend.user.repository.UserRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * docs/API.md "10. Biniş/İniş/Devamsızlık" (bkz. docs/RBAC_MATRIX.md, docs/DATABASE_DESIGN.md "Sefer
 * / Yoklama"). Yetki: ADMIN her zaman; DRIVER/HOSTESS SADECE kendi atandığı sefer için ({@link
 * TripAccessGuard#assertStaffAssigned}, aksi halde 404).
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class AttendanceEventServiceImpl implements AttendanceEventService {

    private final AttendanceEventRepository attendanceEventRepository;
    private final TripRepository tripRepository;
    private final StudentRepository studentRepository;
    private final UserRepository userRepository;
    private final TripAccessGuard tripAccessGuard;
    private final StudentAccessGuard studentAccessGuard;
    private final StudentRouteAssignmentRepository studentRouteAssignmentRepository;
    private final TripAbsenceNoticeRepository absenceNoticeRepository;
    private final AttendanceCorrectionRequestRepository correctionRequestRepository;
    private final TripAudienceResolver audienceResolver;
    private final OperationalNotificationService notificationService;
    private final Clock clock;

    /** §30: {@code recordedAt} sunucu saatinden en fazla bu kadar ileride olabilir (Sprint 5 konum kuralıyla aynı). */
    private static final Duration MAX_FUTURE_SKEW = Duration.ofMinutes(2);
    /** §30: {@code recordedAt} seferin {@code startedAt}'ından en fazla bu kadar önce olabilir. */
    private static final Duration MAX_BEFORE_START = Duration.ofMinutes(5);
    /** §30: tamamlanan sefere telefonda bekleyen yoklama bu süre içinde gönderilebilir. */
    private static final Duration LATE_SYNC_WINDOW = Duration.ofHours(12);

    @Override
    @Transactional(isolation = Isolation.SERIALIZABLE)
    public AttendanceRecordResult recordBoarding(Long tripId, Long studentId, AttendanceSubmission submission,
            AuthenticatedUser principal) {
        Trip trip = getTrip(tripId);
        tripAccessGuard.assertStaffAssigned(tripId, principal);
        Optional<AttendanceEvent> replay = findByClientEventId(trip, studentId, AttendanceEventType.BOARDING, submission);
        if (replay.isPresent()) {
            return new AttendanceRecordResult(replay.get(), false);
        }
        Student student = getRosterStudent(trip, studentId);
        Instant recordedAt = resolveRecordedAt(trip, submission);
        assertNoAdminCorrection(trip, studentId);

        assertNoAbsenceConflict(tripId, studentId);
        assertNotAlreadyRecorded(tripId, studentId, AttendanceEventType.BOARDING);

        return new AttendanceRecordResult(saveEvent(trip, student, AttendanceEventType.BOARDING, null, recordedAt,
                submission, principal), true);
    }

    @Override
    @Transactional(isolation = Isolation.SERIALIZABLE)
    public AttendanceRecordResult recordDropoff(Long tripId, Long studentId, AttendanceSubmission submission,
            AuthenticatedUser principal) {
        Trip trip = getTrip(tripId);
        tripAccessGuard.assertStaffAssigned(tripId, principal);
        Optional<AttendanceEvent> replay = findByClientEventId(trip, studentId, AttendanceEventType.DROPOFF, submission);
        if (replay.isPresent()) {
            return new AttendanceRecordResult(replay.get(), false);
        }
        Student student = getRosterStudent(trip, studentId);
        Instant recordedAt = resolveRecordedAt(trip, submission);
        assertNoAdminCorrection(trip, studentId);

        assertNoAbsenceConflict(tripId, studentId);
        assertBoardingExists(tripId, studentId);
        assertNotAlreadyRecorded(tripId, studentId, AttendanceEventType.DROPOFF);

        return new AttendanceRecordResult(saveEvent(trip, student, AttendanceEventType.DROPOFF, null, recordedAt,
                submission, principal), true);
    }

    @Override
    @Transactional(isolation = Isolation.SERIALIZABLE)
    public AttendanceRecordResult recordAbsence(Long tripId, Long studentId, String reason,
            AttendanceSubmission submission, AuthenticatedUser principal) {
        Trip trip = getTrip(tripId);
        tripAccessGuard.assertStaffAssigned(tripId, principal);
        Optional<AttendanceEvent> replay = findByClientEventId(trip, studentId, AttendanceEventType.ABSENCE, submission);
        if (replay.isPresent()) {
            return new AttendanceRecordResult(replay.get(), false);
        }
        Student student = getRosterStudent(trip, studentId);
        Instant recordedAt = resolveRecordedAt(trip, submission);
        assertNoAdminCorrection(trip, studentId);

        assertNoBoardingOrDropoffConflict(tripId, studentId);
        assertNotAlreadyRecorded(tripId, studentId, AttendanceEventType.ABSENCE);

        return new AttendanceRecordResult(saveEvent(trip, student, AttendanceEventType.ABSENCE, reason, recordedAt,
                submission, principal), true);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<AttendanceEvent> findReplay(Long tripId, Long studentId, AttendanceEventType type,
            AttendanceSubmission submission, AuthenticatedUser principal) {
        Trip trip = getTrip(tripId);
        tripAccessGuard.assertStaffAssigned(tripId, principal);
        if (submission.clientEventId() == null) {
            return Optional.empty();
        }
        return attendanceEventRepository.findByClientEventId(submission.clientEventId())
                .filter(event -> matches(event, trip, studentId, type));
    }

    @Override
    public List<AttendanceEvent> getStudentAttendance(Long studentId, Instant from, Instant to,
            AuthenticatedUser principal) {
        if (!studentRepository.existsById(studentId)) {
            throw NotFoundException.of("Öğrenci", studentId);
        }
        Specification<AttendanceEvent> scope = switch (principal.getRole()) {
            case ADMIN -> Specification.unrestricted();
            case DRIVER -> Specification.allOf(AttendanceEventSpecifications.tripDriverUserIdEquals(principal.getUserId()),
                    AttendanceEventSpecifications.studentOnTripRoster());
            case HOSTESS -> Specification.allOf(AttendanceEventSpecifications.tripHostessUserIdEquals(principal.getUserId()),
                    AttendanceEventSpecifications.studentOnTripRoster());
            case PARENT, STUDENT -> {
                studentAccessGuard.assertReadable(studentId, principal);
                yield Specification.unrestricted();
            }
        };
        Specification<AttendanceEvent> spec = Specification.allOf(
                AttendanceEventSpecifications.hasStudentId(studentId),
                AttendanceEventSpecifications.recordedFrom(from),
                AttendanceEventSpecifications.recordedTo(to),
                scope);
        return attendanceEventRepository.findAll(spec, Sort.by(Sort.Direction.ASC, "recordedAt"));
    }

    @Override
    @Transactional(readOnly = true)
    public List<TripRosterEntryResponse> getRoster(Long tripId, AuthenticatedUser principal) {
        Trip trip = getTrip(tripId);
        tripAccessGuard.assertStaffAssigned(tripId, principal);

        List<StudentRouteAssignment> assignments = studentRouteAssignmentRepository
                .findActiveByRouteAndDirectionAndBusinessDate(
                        trip.getRoute().getId(), trip.getDirection(), trip.getBusinessDate());

        Map<Long, Set<AttendanceEventType>> eventTypesByStudentId = new HashMap<>();
        for (AttendanceEvent event : attendanceEventRepository.findByTripIdAndCorrectionFalse(tripId)) {
            eventTypesByStudentId.computeIfAbsent(event.getStudent().getId(), key -> new HashSet<>())
                    .add(event.getEventType());
        }

        Map<Long, AbsenceNoticeSummary> noticesByStudentId = new HashMap<>();
        for (TripAbsenceNotice notice : absenceNoticeRepository
                .findByTripIdAndStatusOrderByCreatedAtAsc(tripId, AbsenceNoticeStatus.ACTIVE)) {
            noticesByStudentId.put(notice.getStudent().getId(), new AbsenceNoticeSummary(
                    notice.getId(), notice.getNote(), notice.getCreatedAt(), notice.getParent().getFullName()));
        }
        Map<Long, Long> pendingCorrectionByStudentId = new HashMap<>();
        for (AttendanceCorrectionRequest request
                : correctionRequestRepository.findByTripIdAndStatus(tripId, CorrectionStatus.PENDING)) {
            pendingCorrectionByStudentId.put(request.getStudent().getId(), request.getId());
        }

        return assignments.stream()
                .map(assignment -> new TripRosterEntryResponse(
                        assignment.getStudent().getId(),
                        assignment.getStudent().getFullName(),
                        assignment.getStop().getId(),
                        assignment.getStop().getName(),
                        assignment.getStop().getSequenceNo(),
                        assignment.getStop().getPlannedTime(),
                        AttendanceStatusResolver.resolve(eventTypesByStudentId.get(assignment.getStudent().getId())),
                        noticesByStudentId.get(assignment.getStudent().getId()),
                        pendingCorrectionByStudentId.get(assignment.getStudent().getId()),
                        assignment.getStop().getNote()))
                .toList();
    }

    private void assertNotAlreadyRecorded(Long tripId, Long studentId, AttendanceEventType type) {
        if (attendanceEventRepository.findByTripIdAndStudentIdAndEventTypeAndCorrectionFalse(tripId, studentId, type)
                .isPresent()) {
            throw new ConflictException("Bu sefer için bu öğrenciye ait " + type + " kaydı zaten var.");
        }
    }

    private void assertBoardingExists(Long tripId, Long studentId) {
        boolean hasBoarding = attendanceEventRepository
                .findByTripIdAndStudentIdAndEventTypeAndCorrectionFalse(tripId, studentId, AttendanceEventType.BOARDING)
                .isPresent();
        if (!hasBoarding) {
            throw new ConflictException("Önce biniş kaydı olmadan iniş kaydedilemez.");
        }
    }

    private void assertNoAbsenceConflict(Long tripId, Long studentId) {
        boolean hasAbsence = attendanceEventRepository
                .findByTripIdAndStudentIdAndEventTypeAndCorrectionFalse(tripId, studentId, AttendanceEventType.ABSENCE)
                .isPresent();
        if (hasAbsence) {
            throw new ConflictException("Bu öğrenci için bu seferde devamsızlık kaydı var, biniş/iniş eklenemez.");
        }
    }

    private void assertNoBoardingOrDropoffConflict(Long tripId, Long studentId) {
        boolean hasBoarding = attendanceEventRepository
                .findByTripIdAndStudentIdAndEventTypeAndCorrectionFalse(tripId, studentId, AttendanceEventType.BOARDING)
                .isPresent();
        boolean hasDropoff = attendanceEventRepository
                .findByTripIdAndStudentIdAndEventTypeAndCorrectionFalse(tripId, studentId, AttendanceEventType.DROPOFF)
                .isPresent();
        if (hasBoarding || hasDropoff) {
            throw new ConflictException("Bu öğrenci için bu seferde biniş/iniş kaydı var, devamsızlık eklenemez.");
        }
    }

    /**
     * §30: aynı {@code clientEventId} ile yazılmış kayıt varsa ve sefer + öğrenci + tür aynıysa onu döndürür
     * (idempotent tekrar; diğer kurallara takılmaz). Kimlik başka bir kayıt için kullanılmışsa {@code 409}.
     */
    private Optional<AttendanceEvent> findByClientEventId(Trip trip, Long studentId, AttendanceEventType type,
            AttendanceSubmission submission) {
        if (submission.clientEventId() == null) {
            return Optional.empty();
        }
        Optional<AttendanceEvent> existing = attendanceEventRepository.findByClientEventId(submission.clientEventId());
        if (existing.isPresent() && !matches(existing.get(), trip, studentId, type)) {
            throw new ConflictException("Bu clientEventId başka bir yoklama kaydı için kullanılmış.");
        }
        if (existing.isEmpty() && attendanceEventRepository.existsByClientEventIdIncludingVoided(submission.clientEventId())) {
            throw new ConflictException("Bu yoklama kaydı yönetici düzeltmesiyle geçersiz sayılmış; yeniden gönderilmez.");
        }
        return existing;
    }

    private static boolean matches(AttendanceEvent event, Trip trip, Long studentId, AttendanceEventType type) {
        return !event.isCorrection()
                && event.getTrip().getId().equals(trip.getId())
                && event.getStudent().getId().equals(studentId)
                && event.getEventType() == type;
    }

    /**
     * Sefer durumu (§10/§30) ve {@code recordedAt} kuralları; kaydın yazılacağı anı döndürür ({@code recordedAt}
     * yoksa sunucu saati).
     */
    private Instant resolveRecordedAt(Trip trip, AttendanceSubmission submission) {
        Instant now = clock.instant();
        assertTripAcceptsAttendance(trip, submission, now);
        // §30: istemci saati yalnız gerçek bağlantısız gönderimde (clientEventId + recordedAt) dikkate alınır.
        Instant recordedAt = submission.recordedAt();
        if (recordedAt == null || !submission.offline()) {
            return now;
        }
        if (recordedAt.isAfter(now.plus(MAX_FUTURE_SKEW))) {
            throw new BadRequestException("recordedAt gelecekte olamaz.");
        }
        if (trip.getStartedAt() != null && recordedAt.isBefore(trip.getStartedAt().minus(MAX_BEFORE_START))) {
            throw new BadRequestException("recordedAt seferin başlangıcından önce olamaz.");
        }
        if (trip.getStatus() == TripStatus.COMPLETED && trip.getCompletedAt() != null
                && recordedAt.isAfter(trip.getCompletedAt())) {
            throw new BadRequestException("recordedAt seferin bitişinden sonra olamaz.");
        }
        return recordedAt;
    }

    private AttendanceEvent saveEvent(Trip trip, Student student, AttendanceEventType type, String reason,
            Instant recordedAt, AttendanceSubmission submission, AuthenticatedUser principal) {
        AttendanceEvent event = new AttendanceEvent();
        event.setTrip(trip);
        event.setStudent(student);
        event.setEventType(type);
        event.setRecordedAt(recordedAt);
        event.setClientEventId(submission.clientEventId());
        event.setRecordedBy(userRepository.getReferenceById(principal.getUserId()));
        event.setReason(reason);
        event.setCorrection(false);
        AttendanceEvent saved;
        try {
            saved = attendanceEventRepository.save(event);
        } catch (DataIntegrityViolationException ex) {
            throw new ConflictException("Bu sefer+öğrenci+kayıt türü için zaten bir kayıt var.");
        }
        notifyFamily(trip, student, saved);
        return saved;
    }

    /** §28: yoklama olayı → öğrenci + aktif velileri (ATTENDANCE, {@code attendance-event:{id}}; aynı transaction). */
    private void notifyFamily(Trip trip, Student student, AttendanceEvent event) {
        String route = trip.getRoute().getName();
        String name = student.getFullName();
        boolean morning = trip.getDirection() == RouteDirection.MORNING;
        String title;
        String body;
        if (trip.getStatus() != TripStatus.IN_PROGRESS) {
            // §30 geç gönderilen kayıt (sefer kapandıktan sonra telefondan geldi): gerçek saatiyle, geçmiş zamanla.
            String at = TripLabels.time(java.time.LocalTime.ofInstant(event.getRecordedAt(), java.time.ZoneId.of("Europe/Istanbul")));
            switch (event.getEventType()) {
                case BOARDING -> {
                    title = "Servise bindi";
                    body = name + " saat " + at + "'de servise binmişti (" + route + "). Kayıt bağlantı gelince iletildi.";
                }
                case DROPOFF -> {
                    title = morning ? "Okula ulaştı" : "Eve bırakıldı";
                    body = name + " saat " + at + "'de " + (morning ? "okula ulaşmıştı" : "evine bırakılmıştı") + " ("
                            + route + "). Kayıt bağlantı gelince iletildi.";
                }
                case ABSENCE -> {
                    title = "Servise binmedi";
                    body = name + " " + TripLabels.direction(trip.getDirection()).toLowerCase(java.util.Locale.forLanguageTag("tr"))
                            + " seferinde servise binmemişti (" + route + "). Kayıt bağlantı gelince iletildi.";
                }
                default -> {
                    return;
                }
            }
            notificationService.notify(audienceResolver.familyUsersOfStudent(student), NotificationCategory.ATTENDANCE,
                    title, body, "attendance-event:" + event.getId(), NotificationLinks.MY_SERVICE);
            return;
        }
        switch (event.getEventType()) {
            case BOARDING -> {
                title = "Servise bindi";
                body = morning
                        ? name + " servise bindi (" + route + "), okula doğru yolda."
                        : name + " okul çıkışı servise bindi (" + route + "), eve doğru yolda.";
            }
            case DROPOFF -> {
                title = morning ? "Okula ulaştı" : "Eve bırakıldı";
                body = morning
                        ? name + " servisle (" + route + ") okula ulaştı."
                        : name + " servisle (" + route + ") evine bırakıldı.";
            }
            case ABSENCE -> {
                title = "Servise binmedi";
                body = name + " bugünkü " + TripLabels.direction(trip.getDirection()).toLowerCase(java.util.Locale.forLanguageTag("tr"))
                        + " seferinde servise binmedi (" + route + ").";
            }
            default -> {
                return;
            }
        }
        notificationService.notify(audienceResolver.familyUsersOfStudent(student), NotificationCategory.ATTENDANCE,
                title, body, "attendance-event:" + event.getId(), NotificationLinks.MY_SERVICE);
    }

    private Trip getTrip(Long tripId) {
        return tripRepository.findById(tripId).orElseThrow(() -> NotFoundException.of("Sefer", tripId));
    }

    /**
     * Güvenlik denetimi Y-3: öğrenci seferin geçerli yolcu listesinde olmalıdır (güzergâh + yön + iş günü için
     * aktif atama; roster ekranıyla AYNI kural). Var olmayan ve listede olmayan öğrenci aynı 404'ü alır
     * (öğrencinin varlığı ya da başka güzergâhtaki ataması sızdırılmaz).
     */
    private Student getRosterStudent(Trip trip, Long studentId) {
        if (studentId == null || !studentRouteAssignmentRepository.isOnRoster(studentId, trip.getRoute().getId(),
                trip.getDirection(), trip.getBusinessDate())) {
            throw NotFoundException.of("Öğrenci", studentId);
        }
        return studentRepository.findById(studentId).orElseThrow(() -> NotFoundException.of("Öğrenci", studentId));
    }

    /**
     * Canlı yoklama yalnızca yoldaki ({@code IN_PROGRESS}) seferde girilir (arayüz kuralı F-9 ile aynı).
     * Planlanan, tamamlanan veya iptal edilen seferdeki değişiklikler yoklama düzeltme talebi akışından
     * (ADMIN onaylı, denetim kayıtlı) yapılır. Sprint 10 (§30) istisnası: {@code clientEventId} ve
     * {@code recordedAt} birlikte verilmişse telefonda bekleyen kayıt, sefer bitişinden itibaren 12 saat içinde
     * {@code COMPLETED} sefere de yazılabilir.
     */
    private void assertTripAcceptsAttendance(Trip trip, AttendanceSubmission submission, Instant now) {
        boolean lateSync = trip.getStatus() == TripStatus.COMPLETED
                && submission.offline()
                && trip.getCompletedAt() != null
                && !now.isAfter(trip.getCompletedAt().plus(LATE_SYNC_WINDOW));
        if (trip.getStatus() != TripStatus.IN_PROGRESS && !lateSync) {
            throw new ConflictException("Yoklama yalnızca yoldaki (başlamış) seferde girilebilir. Geçmiş seferler için "
                    + "yoklama düzeltme talebi açın.");
        }
        if (lateSync) {
            log.info("Geç yoklama gönderimi: trip={}, clientEventId={}", trip.getId(), submission.clientEventId());
        }
    }

    /** §30: sefer kapandıktan sonra yöneticinin düzelttiği öğrenciye telefondan geç kayıt yazılamaz. */
    private void assertNoAdminCorrection(Trip trip, Long studentId) {
        if (trip.getStatus() != TripStatus.IN_PROGRESS
                && attendanceEventRepository.existsCorrectedOrVoided(trip.getId(), studentId)) {
            throw new ConflictException("Bu öğrencinin bu seferdeki yoklaması yönetici tarafından düzeltilmiş; "
                    + "telefondan gelen geç kayıt kabul edilmez.");
        }
    }
}
