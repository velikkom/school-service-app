package com.okulservisi.backend.tracking.service;

import com.okulservisi.backend.attendance.entity.AttendanceEvent;
import com.okulservisi.backend.attendance.entity.AttendanceEventType;
import com.okulservisi.backend.attendance.repository.AttendanceEventRepository;
import com.okulservisi.backend.notification.entity.NotificationCategory;
import com.okulservisi.backend.notification.service.NotificationLinks;
import com.okulservisi.backend.notification.service.OperationalNotificationService;
import com.okulservisi.backend.route.entity.RouteDirection;
import com.okulservisi.backend.route.entity.Stop;
import com.okulservisi.backend.route.entity.StudentRouteAssignment;
import com.okulservisi.backend.route.repository.StudentRouteAssignmentRepository;
import com.okulservisi.backend.route.service.AssignmentSuggester;
import com.okulservisi.backend.student.entity.Student;
import com.okulservisi.backend.trip.entity.Trip;
import com.okulservisi.backend.trip.entity.TripStatus;
import com.okulservisi.backend.trip.policy.TripAudienceResolver;
import com.okulservisi.backend.trip.repository.TripRepository;
import java.util.HashSet;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * docs/API.md §28 "Araç öğrencinin durağına ≤ 1000 m" olayı. Konum yazımından ayrı bir transaction'da
 * ({@link Propagation#REQUIRES_NEW}) çalışır: bildirim tarafındaki herhangi bir hata konum kaydını geri
 * almaz (çağıran {@code TrackingServiceImpl} hatayı yakalayıp loglar).
 *
 * <p>Çağrı başına yolcu listesi + duraklar tek sorguyla, seferin yoklama kayıtları tek sorguyla okunur.
 * MORNING'de BOARDING'i, EVENING'de DROPOFF'u (ve her iki yönde ABSENCE'ı) olan öğrenci atlanır; durak
 * konumu olmayan öğrenci için olay yoktur. Tekrar engeli: {@code trip:{id}:approach:{studentId}} anahtarı
 * ({@code ON CONFLICT DO NOTHING}).
 */
@Component
@RequiredArgsConstructor
public class TripApproachNotifier {

    /** §28: yaklaşma eşiği (metre). */
    public static final double APPROACH_RADIUS_METERS = 1000;

    private final TripRepository tripRepository;
    private final StudentRouteAssignmentRepository assignmentRepository;
    private final AttendanceEventRepository attendanceEventRepository;
    private final TripAudienceResolver audienceResolver;
    private final OperationalNotificationService notificationService;

    /** @return yeni yazılan bildirim sayısı. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public int checkApproach(Long tripId, double lat, double lng) {
        Trip trip = tripRepository.findById(tripId).orElse(null);
        if (trip == null || trip.getStatus() != TripStatus.IN_PROGRESS) {
            return 0;
        }
        RouteDirection direction = trip.getDirection();
        AttendanceEventType doneType = direction == RouteDirection.MORNING
                ? AttendanceEventType.BOARDING : AttendanceEventType.DROPOFF;
        Set<Long> done = new HashSet<>();
        for (AttendanceEvent event : attendanceEventRepository.findByTripIdAndCorrectionFalse(tripId)) {
            if (event.getEventType() == doneType || event.getEventType() == AttendanceEventType.ABSENCE) {
                done.add(event.getStudent().getId());
            }
        }

        int inserted = 0;
        Set<Long> seen = new HashSet<>();
        for (StudentRouteAssignment assignment : assignmentRepository.findActiveWithStudentAndStop(
                trip.getRoute().getId(), direction, trip.getBusinessDate())) {
            Student student = assignment.getStudent();
            if (!seen.add(student.getId()) || done.contains(student.getId())) {
                continue;
            }
            Stop stop = assignment.getStop();
            if (stop == null || stop.getLatitude() == null || stop.getLongitude() == null) {
                continue;
            }
            double distance = AssignmentSuggester.haversineMeters(lat, lng,
                    stop.getLatitude().doubleValue(), stop.getLongitude().doubleValue());
            if (distance > APPROACH_RADIUS_METERS) {
                continue;
            }
            String body = direction == RouteDirection.MORNING
                    ? student.getFullName() + " için servis (" + trip.getRoute().getName()
                            + ") durağa yaklaşıyor. Hazırlanabilirsiniz."
                    : student.getFullName() + " servisle (" + trip.getRoute().getName() + ") inişe yaklaşıyor.";
            inserted += notificationService.notify(audienceResolver.familyUsersOfStudent(student),
                    NotificationCategory.APPROACH, "Servis yaklaşıyor", body,
                    "trip:" + tripId + ":approach:" + student.getId(), NotificationLinks.MY_SERVICE);
        }
        return inserted;
    }
}
