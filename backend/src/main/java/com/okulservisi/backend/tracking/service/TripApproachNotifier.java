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
import com.okulservisi.backend.route.repository.StopRepository;
import com.okulservisi.backend.route.repository.StudentRouteAssignmentRepository;
import com.okulservisi.backend.route.service.AssignmentSuggester;
import com.okulservisi.backend.student.entity.Student;
import com.okulservisi.backend.trip.entity.Trip;
import com.okulservisi.backend.trip.entity.TripStatus;
import com.okulservisi.backend.trip.policy.TripAudienceResolver;
import com.okulservisi.backend.trip.repository.TripRepository;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * docs/API.md §28 yaklaşma olayı: araç (a) öğrencinin durağından bir önceki durağa (güzergâh sırası,
 * {@code Stop.sequenceNo}) ≤ 100 m VEYA (b) öğrencinin kendi durağına ≤ 400 m. İlk duraktaki öğrenci ya da
 * konumsuz önceki durak için (a) yoktur; konumsuz kendi durak için (b) yoktur. Konum yazımından ayrı bir transaction'da
 * ({@link Propagation#REQUIRES_NEW}) çalışır: bildirim tarafındaki herhangi bir hata konum kaydını geri
 * almaz (çağıran {@code TrackingServiceImpl} hatayı yakalayıp loglar).
 *
 * <p>Çağrı başına yolcu listesi + duraklar tek sorguyla, seferin yoklama kayıtları tek sorguyla okunur.
 * MORNING'de BOARDING'i, EVENING'de DROPOFF'u (ve her iki yönde ABSENCE'ı) olan öğrenci atlanır; durak
 * konum kuralları yukarıda. Tekrar engeli: {@code trip:{id}:approach:{studentId}} anahtarı
 * ({@code ON CONFLICT DO NOTHING}).
 */
@Component
@RequiredArgsConstructor
public class TripApproachNotifier {

    /** §28 (a): araç öğrencinin durağından bir ÖNCEKİ durağa (sequenceNo sırası) bu mesafedeyse. */
    public static final double PREVIOUS_STOP_RADIUS_METERS = 100;

    /** §28 (b): araç öğrencinin kendi durağına bu mesafedeyse. */
    public static final double OWN_STOP_RADIUS_METERS = 400;

    private final TripRepository tripRepository;
    private final StudentRouteAssignmentRepository assignmentRepository;
    private final StopRepository stopRepository;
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

        // Güzergâhın durakları sırasıyla bir kez: her durağın bir öncekini bul.
        List<Stop> stops = stopRepository.findByRouteIdOrderBySequenceNoAsc(trip.getRoute().getId());
        Map<Long, Stop> previousOf = new HashMap<>();
        for (int i = 1; i < stops.size(); i++) {
            previousOf.put(stops.get(i).getId(), stops.get(i - 1));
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
            if (stop == null) {
                continue;
            }
            boolean nearOwn = within(stop, lat, lng, OWN_STOP_RADIUS_METERS);
            boolean nearPrevious = within(previousOf.get(stop.getId()), lat, lng, PREVIOUS_STOP_RADIUS_METERS);
            if (!nearOwn && !nearPrevious) {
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

    /** Durak ve konumu varsa ve araç {@code radius} metre içindeyse. */
    private static boolean within(Stop stop, double lat, double lng, double radius) {
        if (stop == null || stop.getLatitude() == null || stop.getLongitude() == null) {
            return false;
        }
        return AssignmentSuggester.haversineMeters(lat, lng, stop.getLatitude().doubleValue(),
                stop.getLongitude().doubleValue()) <= radius;
    }
}
