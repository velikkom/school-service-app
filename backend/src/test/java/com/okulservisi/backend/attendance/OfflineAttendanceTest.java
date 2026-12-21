package com.okulservisi.backend.attendance;

import static org.assertj.core.api.Assertions.assertThat;

import com.okulservisi.backend.attendance.dto.response.AttendanceEventResponse;
import com.okulservisi.backend.attendance.entity.AttendanceEventType;
import com.okulservisi.backend.attendance.repository.AttendanceEventRepository;
import com.okulservisi.backend.common.web.ApiError;
import com.okulservisi.backend.route.entity.RouteDirection;
import com.okulservisi.backend.student.entity.Student;
import com.okulservisi.backend.support.AbstractOperationsTest;
import com.okulservisi.backend.trip.entity.Trip;
import com.okulservisi.backend.trip.entity.TripStatus;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

/**
 * Sprint 10 — docs/API.md §30 "Bağlantısız yoklama" (V27): {@code clientEventId} / {@code recordedAt},
 * idempotent tekrar (201 → 200, yeni satır ve bildirim yok), kimlik çakışması (409), biçim (400),
 * {@code recordedAt} sınırları, tamamlanan sefere 12 saat içinde geç gönderim, eşzamanlı aynı kimlik ve alanlar
 * olmadan eski §10 davranışı. Gerçek PostgreSQL (Testcontainers).
 *
 * <p>Uygulama saati {@code Clock.systemUTC()} (test profilinde de; değiştirilebilir saat bean'i yok). Bu yüzden
 * zaman sınırları seferin {@code startedAt}/{@code completedAt} alanları DB'de {@code Instant.now()} etrafında
 * bol paylı (≥1 dk) ayarlanarak sınanır.
 */
class OfflineAttendanceTest extends AbstractOperationsTest {

    private static final String UUID_MESSAGE = "clientEventId geçerli bir UUID olmalıdır.";

    @Autowired
    private AttendanceEventRepository attendanceEventRepository;

    // ------------------------------------------------------------------ yardımcılar

    private static Instant now() {
        return Instant.now().truncatedTo(ChronoUnit.MILLIS);
    }

    private void setTripState(Scenario s, TripStatus status, Instant startedAt, Instant completedAt) {
        Trip trip = tripRepository.findById(s.trip.id()).orElseThrow();
        trip.setStatus(status);
        trip.setStartedAt(startedAt);
        trip.setCompletedAt(completedAt);
        tripRepository.save(trip);
    }

    /** Yoldaki sefer, 1 saat önce başladı. */
    private Scenario liveScenario(LocalDate date) {
        Scenario s = scenario(RouteDirection.MORNING, date);
        setTripState(s, TripStatus.IN_PROGRESS, now().minus(Duration.ofHours(1)), null);
        return s;
    }

    private static Map<String, Object> body(Long studentId, Object clientEventId, Instant recordedAt) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("studentId", studentId);
        if (clientEventId != null) {
            body.put("clientEventId", clientEventId.toString());
        }
        if (recordedAt != null) {
            body.put("recordedAt", recordedAt.toString());
        }
        return body;
    }

    private String url(Scenario s, String kind) {
        return "/api/trips/" + s.trip.id() + "/attendance-events/" + kind;
    }

    private ResponseEntity<AttendanceEventResponse> post(Scenario s, String kind, Map<String, Object> body,
            HttpHeaders headers) {
        return restTemplate().exchange(url(s, kind), HttpMethod.POST, new HttpEntity<>(body, headers),
                AttendanceEventResponse.class);
    }

    private ResponseEntity<ApiError> postError(Scenario s, String kind, Map<String, Object> body, HttpHeaders headers) {
        return restTemplate().exchange(url(s, kind), HttpMethod.POST, new HttpEntity<>(body, headers), ApiError.class);
    }

    private int rows(Scenario s) {
        return attendanceEventRepository.findByTripIdAndCorrectionFalse(s.trip.id()).size();
    }

    private long familyNotifications(Scenario s, Long eventId) {
        return notificationCount(s.parentUser, "attendance-event:" + eventId);
    }

    private Student secondRosterStudent(Scenario s) {
        Student other = student("Öğrenci2 " + UUID.randomUUID().toString().substring(0, 6), null);
        assign(other, s.stop1, s.trip.businessDate().minusDays(30), null);
        return other;
    }

    // ------------------------------------------------------------------ eski davranış (§10)

    @Test
    void withoutNewFields_behaviourIsUnchanged_200_andDuplicate409() {
        Scenario s = liveScenario(LocalDate.of(2027, 4, 1));
        HttpHeaders hostess = auth(s.hostess.getUser());
        Instant before = now();

        ResponseEntity<AttendanceEventResponse> first =
                post(s, "boardings", body(s.student.getId(), null, null), hostess);
        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(first.getBody().clientEventId()).isNull();
        assertThat(first.getBody().eventType()).isEqualTo(AttendanceEventType.BOARDING);
        // recordedAt yoksa sunucu saati.
        assertThat(first.getBody().recordedAt()).isBetween(before.minusSeconds(1), now().plusSeconds(1));
        assertThat(familyNotifications(s, first.getBody().id())).isEqualTo(1);

        ResponseEntity<ApiError> dup = postError(s, "boardings", body(s.student.getId(), null, null), hostess);
        assertThat(dup.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(rows(s)).isEqualTo(1);

        // Aynı tür için eski kayıt varken yeni bir clientEventId ile gönderim de 409 (unique kuralı geçerli).
        assertThat(postError(s, "boardings", body(s.student.getId(), UUID.randomUUID(), now()), hostess)
                .getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(rows(s)).isEqualTo(1);

        // Eski uç davranışı: başlamamış (PLANNED) sefere yoklama 409.
        Scenario planned = scenario(RouteDirection.MORNING, LocalDate.of(2027, 4, 2));
        assertThat(postError(planned, "boardings", body(planned.student.getId(), null, null),
                auth(planned.hostess.getUser())).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void recordedAtAlone_onLiveTrip_isIgnored_serverTimeUsed() {
        Scenario s = liveScenario(LocalDate.of(2027, 4, 3));
        Instant at = now().minus(Duration.ofMinutes(20));
        Instant before = now();
        ResponseEntity<AttendanceEventResponse> r =
                post(s, "boardings", body(s.student.getId(), null, at), auth(s.driver.getUser()));
        assertThat(r.getStatusCode()).isEqualTo(HttpStatus.OK);
        // Güvenlik: istemci saati yalnız clientEventId ile birlikte (gerçek bağlantısız gönderim) kabul edilir.
        assertThat(r.getBody().recordedAt()).isAfterOrEqualTo(before.minusSeconds(1));
        var stored = attendanceEventRepository.findById(r.getBody().id()).orElseThrow();
        assertThat(stored.getReceivedAt()).isNotNull();
        assertThat(r.getBody().clientEventId()).isNull();
    }

    // ------------------------------------------------------------------ idempotency

    @Test
    void clientEventId_firstWrite201_repeat200_sameBody_noNewRowOrNotification() {
        Scenario s = liveScenario(LocalDate.of(2027, 4, 5));
        HttpHeaders hostess = auth(s.hostess.getUser());
        UUID id = UUID.randomUUID();
        Instant at = now().minus(Duration.ofMinutes(10));

        ResponseEntity<AttendanceEventResponse> first = post(s, "boardings", body(s.student.getId(), id, at), hostess);
        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        AttendanceEventResponse created = first.getBody();
        assertThat(created.clientEventId()).isEqualTo(id);
        assertThat(created.recordedAt()).isEqualTo(at);
        assertThat(created.studentId()).isEqualTo(s.student.getId());
        assertThat(familyNotifications(s, created.id())).isEqualTo(1);
        assertThat(notificationCount(s.studentUser, "attendance-event:" + created.id())).isEqualTo(1);

        // Aynı istek tekrar: 200, aynı gövde.
        ResponseEntity<AttendanceEventResponse> again = post(s, "boardings", body(s.student.getId(), id, at), hostess);
        assertThat(again.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(again.getBody()).isEqualTo(created);

        // Farklı recordedAt / başka personel (şoför) ile tekrar: yine mevcut kayıt döner.
        ResponseEntity<AttendanceEventResponse> otherTime = post(s, "boardings",
                body(s.student.getId(), id, at.plusSeconds(30)), auth(s.driver.getUser()));
        assertThat(otherTime.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(otherTime.getBody()).isEqualTo(created);

        assertThat(rows(s)).isEqualTo(1);
        assertThat(familyNotifications(s, created.id())).isEqualTo(1);
        assertThat(attendanceEventRepository.findByClientEventId(id)).isPresent();
    }

    @Test
    void idempotentReplay_isNotBlockedByLaterRecords() {
        // §30: "idempotent tekrar bu kontrollere takılmaz" — biniş + iniş yazıldıktan sonra binişin tekrarı 200.
        Scenario s = liveScenario(LocalDate.of(2027, 4, 6));
        HttpHeaders hostess = auth(s.hostess.getUser());
        UUID boardingId = UUID.randomUUID();
        UUID dropoffId = UUID.randomUUID();

        ResponseEntity<AttendanceEventResponse> boarding =
                post(s, "boardings", body(s.student.getId(), boardingId, now().minusSeconds(120)), hostess);
        assertThat(boarding.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(post(s, "dropoffs", body(s.student.getId(), dropoffId, now().minusSeconds(60)), hostess)
                .getStatusCode()).isEqualTo(HttpStatus.CREATED);

        ResponseEntity<AttendanceEventResponse> replay =
                post(s, "boardings", body(s.student.getId(), boardingId, now().minusSeconds(120)), hostess);
        assertThat(replay.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(replay.getBody().id()).isEqualTo(boarding.getBody().id());
        assertThat(rows(s)).isEqualTo(2);
    }

    @Test
    void sameClientEventId_forOtherStudentTypeOrTrip_is409() {
        Scenario s = liveScenario(LocalDate.of(2027, 4, 7));
        HttpHeaders hostess = auth(s.hostess.getUser());
        UUID id = UUID.randomUUID();
        assertThat(post(s, "boardings", body(s.student.getId(), id, now()), hostess).getStatusCode())
                .isEqualTo(HttpStatus.CREATED);

        // Başka öğrenci.
        Student other = secondRosterStudent(s);
        assertThat(postError(s, "boardings", body(other.getId(), id, now()), hostess).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);
        // Başka tür (iniş; biniş var, yani yalnız kimlik çakışması engeller).
        assertThat(postError(s, "dropoffs", body(s.student.getId(), id, now()), hostess).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);
        // Başka tür (devamsızlık).
        Map<String, Object> absence = body(other.getId(), id, now());
        absence.put("reason", "Hasta");
        assertThat(postError(s, "absences", absence, hostess).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        // Başka sefer (ADMIN, aynı kimlik).
        Scenario s2 = liveScenario(LocalDate.of(2027, 4, 8));
        assertThat(postError(s2, "boardings", body(s2.student.getId(), id, now()), auth(s2.admin)).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);

        assertThat(rows(s)).isEqualTo(1);
        assertThat(rows(s2)).isZero();
        // Diğer öğrenci kimliksiz gönderimle yine yazılabilir (yalnız kimlik çakışmıştı).
        assertThat(post(s, "boardings", body(other.getId(), null, null), hostess).getStatusCode())
                .isEqualTo(HttpStatus.OK);
    }

    @Test
    void unassignedStaff_withExistingClientEventId_gets404_notTheRecord() {
        Scenario s = liveScenario(LocalDate.of(2027, 4, 9));
        UUID id = UUID.randomUUID();
        assertThat(post(s, "boardings", body(s.student.getId(), id, now()), auth(s.hostess.getUser()))
                .getStatusCode()).isEqualTo(HttpStatus.CREATED);
        ResponseEntity<ApiError> stranger =
                postError(s, "boardings", body(s.student.getId(), id, now()), auth(driver().getUser()));
        assertThat(stranger.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(postError(s, "boardings", body(s.student.getId(), id, now()), auth(s.parentUser))
                .getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    }

    // ------------------------------------------------------------------ biçim / recordedAt

    @Test
    void malformedClientEventId_is400() {
        Scenario s = liveScenario(LocalDate.of(2027, 4, 12));
        HttpHeaders hostess = auth(s.hostess.getUser());
        // UUID.fromString'in kabul ettiği kısa biçim de reddedilir (kanonik 8-4-4-4-12 şart).
        for (String bad : List.of("not-a-uuid", "1-2-3-4-5", "", "123e4567e89b12d3a456426614174000",
                "123e4567-e89b-12d3-a456-4266141740001")) {
            ResponseEntity<ApiError> r = postError(s, "boardings", body(s.student.getId(), bad, null), hostess);
            assertThat(r.getStatusCode()).as(bad).isEqualTo(HttpStatus.BAD_REQUEST);
            assertThat(r.getBody().message()).as(bad).isEqualTo(UUID_MESSAGE);
        }
        assertThat(rows(s)).isZero();

        // Büyük harfli kanonik biçim kabul edilir.
        UUID id = UUID.randomUUID();
        ResponseEntity<AttendanceEventResponse> upper = post(s, "boardings",
                body(s.student.getId(), id.toString().toUpperCase(), null), hostess);
        assertThat(upper.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(upper.getBody().clientEventId()).isEqualTo(id);
        // Küçük harfle tekrar: aynı kimlik → 200.
        assertThat(post(s, "boardings", body(s.student.getId(), id, null), hostess).getStatusCode())
                .isEqualTo(HttpStatus.OK);
    }

    @Test
    void recordedAt_futureAndBeforeStart_rules() {
        Instant startedAt = now().minus(Duration.ofHours(1));
        Scenario s = scenario(RouteDirection.AFTERNOON, LocalDate.of(2027, 4, 13));
        setTripState(s, TripStatus.IN_PROGRESS, startedAt, null);
        HttpHeaders hostess = auth(s.hostess.getUser());

        ResponseEntity<ApiError> future = postError(s, "boardings",
                body(s.student.getId(), UUID.randomUUID(), now().plus(Duration.ofMinutes(5))), hostess);
        assertThat(future.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(future.getBody().message()).isEqualTo("recordedAt gelecekte olamaz.");
        // Kimliksiz gönderimde recordedAt hiç dikkate alınmaz (bkz. recordedAtAlone_onLiveTrip_isIgnored_serverTimeUsed).

        ResponseEntity<ApiError> tooEarly = postError(s, "boardings",
                body(s.student.getId(), UUID.randomUUID(), startedAt.minus(Duration.ofMinutes(6))), hostess);
        assertThat(tooEarly.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(rows(s)).isZero();

        // startedAt − 4 dk: kabul.
        Instant early = startedAt.minus(Duration.ofMinutes(4));
        ResponseEntity<AttendanceEventResponse> ok =
                post(s, "boardings", body(s.student.getId(), UUID.randomUUID(), early), hostess);
        assertThat(ok.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(ok.getBody().recordedAt()).isEqualTo(early);

        // now + 1 dk (2 dk saat kayması içinde): kabul.
        Instant skew = now().plus(Duration.ofMinutes(1));
        ResponseEntity<AttendanceEventResponse> skewOk =
                post(s, "dropoffs", body(s.student.getId(), UUID.randomUUID(), skew), hostess);
        assertThat(skewOk.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(skewOk.getBody().recordedAt()).isEqualTo(skew);
    }

    @Test
    void recordedAt_isTruncatedToMicros() {
        Scenario s = liveScenario(LocalDate.of(2027, 4, 14));
        Instant nanos = now().minusSeconds(30).plusNanos(1_234_567); // ...234567 ns: alt-mikro saniye kısmı var
        ResponseEntity<AttendanceEventResponse> r = post(s, "boardings",
                body(s.student.getId(), UUID.randomUUID(), nanos), auth(s.hostess.getUser()));
        assertThat(r.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(r.getBody().recordedAt()).isEqualTo(nanos.truncatedTo(ChronoUnit.MICROS));
    }

    // ------------------------------------------------------------------ tamamlanan sefer (geç gönderim)

    @Test
    void completedTrip_acceptsOfflineRecordWithin12h_andNotifiesOnce() {
        Instant completedAt = now().minus(Duration.ofHours(11).plusMinutes(58));
        Instant startedAt = completedAt.minus(Duration.ofMinutes(50));
        Scenario s = scenario(RouteDirection.MORNING, LocalDate.of(2027, 4, 15));
        setTripState(s, TripStatus.COMPLETED, startedAt, completedAt);
        HttpHeaders hostess = auth(s.hostess.getUser());
        UUID id = UUID.randomUUID();
        Instant at = completedAt.minus(Duration.ofMinutes(10));

        ResponseEntity<AttendanceEventResponse> late = post(s, "boardings", body(s.student.getId(), id, at), hostess);
        assertThat(late.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(late.getBody().recordedAt()).isEqualTo(at);
        assertThat(familyNotifications(s, late.getBody().id())).isEqualTo(1);
        assertThat(notificationCount(s.studentUser, "attendance-event:" + late.getBody().id())).isEqualTo(1);
        // Geç gelen kayıt: gerçek saatiyle ve geçmiş zamanla bildirilir ("okula doğru yolda" denmez).
        String lateBody = notificationRepository.findAll().stream()
                .filter(n -> ("attendance-event:" + late.getBody().id()).equals(n.getEventKey())
                        && n.getRecipient().getId().equals(s.parentUser.getId()))
                .findFirst().orElseThrow().getBody();
        assertThat(lateBody).contains("servise binmişti").contains("Kayıt bağlantı gelince iletildi.")
                .doesNotContain("yolda");

        // Geç gönderimin tekrarı: 200, yeni bildirim yok.
        assertThat(post(s, "boardings", body(s.student.getId(), id, at), hostess).getStatusCode())
                .isEqualTo(HttpStatus.OK);
        assertThat(familyNotifications(s, late.getBody().id())).isEqualTo(1);

        // Diğer §10 kuralları geçerli: aynı öğrenci için devamsızlık (biniş var) 409.
        assertThat(postError(s, "absences", body(s.student.getId(), UUID.randomUUID(), at), hostess).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);
        // recordedAt = completedAt sınırı kabul (≤ completedAt).
        assertThat(post(s, "dropoffs", body(s.student.getId(), UUID.randomUUID(), completedAt), hostess)
                .getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(rows(s)).isEqualTo(2);
    }

    @Test
    void completedTrip_dropoffWithoutBoarding_stillRejected() {
        Instant completedAt = now().minus(Duration.ofHours(1));
        Scenario s = scenario(RouteDirection.MORNING, LocalDate.of(2027, 4, 16));
        setTripState(s, TripStatus.COMPLETED, completedAt.minus(Duration.ofHours(1)), completedAt);
        assertThat(postError(s, "dropoffs",
                body(s.student.getId(), UUID.randomUUID(), completedAt.minusSeconds(60)), auth(s.driver.getUser()))
                .getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(rows(s)).isZero();
    }

    @Test
    void completedTrip_requiresBothFields_otherwise409() {
        Instant completedAt = now().minus(Duration.ofHours(1));
        Scenario s = scenario(RouteDirection.MORNING, LocalDate.of(2027, 4, 19));
        setTripState(s, TripStatus.COMPLETED, completedAt.minus(Duration.ofHours(1)), completedAt);
        HttpHeaders hostess = auth(s.hostess.getUser());
        Instant at = completedAt.minus(Duration.ofMinutes(5));

        assertThat(postError(s, "boardings", body(s.student.getId(), null, null), hostess).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);
        assertThat(postError(s, "boardings", body(s.student.getId(), UUID.randomUUID(), null), hostess)
                .getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(postError(s, "boardings", body(s.student.getId(), null, at), hostess).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);
        assertThat(rows(s)).isZero();
    }

    @Test
    void completedTrip_recordedAtAfterCompletedAt_is400() {
        Instant completedAt = now().minus(Duration.ofHours(1));
        Scenario s = scenario(RouteDirection.MORNING, LocalDate.of(2027, 4, 20));
        setTripState(s, TripStatus.COMPLETED, completedAt.minus(Duration.ofHours(1)), completedAt);
        ResponseEntity<ApiError> r = postError(s, "boardings",
                body(s.student.getId(), UUID.randomUUID(), completedAt.plus(Duration.ofMinutes(1))),
                auth(s.hostess.getUser()));
        assertThat(r.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(rows(s)).isZero();
    }

    @Test
    void completedTrip_after12h_is409_butReplayOfExistingIdStill200() {
        Instant completedAt = now().minus(Duration.ofHours(5));
        Scenario s = scenario(RouteDirection.MORNING, LocalDate.of(2027, 4, 21));
        setTripState(s, TripStatus.COMPLETED, completedAt.minus(Duration.ofHours(1)), completedAt);
        HttpHeaders hostess = auth(s.hostess.getUser());
        UUID id = UUID.randomUUID();
        Instant at = completedAt.minus(Duration.ofMinutes(30));
        ResponseEntity<AttendanceEventResponse> first = post(s, "boardings", body(s.student.getId(), id, at), hostess);
        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.CREATED);

        // Sefer bitişi 12 saat 2 dk önceye çekilir: pencere kapandı.
        Instant oldCompleted = now().minus(Duration.ofHours(12).plusMinutes(2));
        setTripState(s, TripStatus.COMPLETED, oldCompleted.minus(Duration.ofHours(1)), oldCompleted);

        ResponseEntity<ApiError> tooLate = postError(s, "dropoffs",
                body(s.student.getId(), UUID.randomUUID(), oldCompleted.minusSeconds(60)), hostess);
        assertThat(tooLate.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(tooLate.getBody().message()).startsWith("Yoklama yalnızca yoldaki");

        // Daha önce yazılmış kimliğin tekrarı 12 saatten sonra da 200, aynı kayıt, yeni bildirim yok.
        ResponseEntity<AttendanceEventResponse> replay = post(s, "boardings", body(s.student.getId(), id, at), hostess);
        assertThat(replay.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(replay.getBody()).isEqualTo(first.getBody());
        assertThat(familyNotifications(s, first.getBody().id())).isEqualTo(1);
        assertThat(rows(s)).isEqualTo(1);
    }

    @Test
    void plannedOrCancelledTrip_rejectsOfflineRecord_409() {
        Scenario planned = scenario(RouteDirection.MORNING, LocalDate.of(2027, 4, 22));
        assertThat(postError(planned, "boardings",
                body(planned.student.getId(), UUID.randomUUID(), now().minusSeconds(60)),
                auth(planned.hostess.getUser())).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);

        Scenario cancelled = scenario(RouteDirection.MORNING, LocalDate.of(2027, 4, 23));
        // İptal edilmiş, completedAt dolu olsa bile geç gönderim yalnız COMPLETED için.
        setTripState(cancelled, TripStatus.CANCELLED, null, now().minus(Duration.ofHours(1)));
        assertThat(postError(cancelled, "boardings",
                body(cancelled.student.getId(), UUID.randomUUID(), now().minus(Duration.ofHours(2))),
                auth(cancelled.hostess.getUser())).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(rows(planned)).isZero();
        assertThat(rows(cancelled)).isZero();
    }

    @Test
    void absence_withClientEventId_keepsReason() {
        Scenario s = liveScenario(LocalDate.of(2027, 4, 26));
        UUID id = UUID.randomUUID();
        Map<String, Object> body = body(s.student.getId(), id, now().minusSeconds(90));
        body.put("reason", "Durakta yoktu");
        ResponseEntity<AttendanceEventResponse> r = post(s, "absences", body, auth(s.driver.getUser()));
        assertThat(r.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(r.getBody().reason()).isEqualTo("Durakta yoktu");
        assertThat(r.getBody().eventType()).isEqualTo(AttendanceEventType.ABSENCE);
        assertThat(familyNotifications(s, r.getBody().id())).isEqualTo(1);
        assertThat(post(s, "absences", body, auth(s.driver.getUser())).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(familyNotifications(s, r.getBody().id())).isEqualTo(1);
    }

    // ------------------------------------------------------------------ eşzamanlılık

    @Test
    void concurrentSameClientEventId_exactlyOneRow_one201_rest200_oneNotification() throws Exception {
        for (int round = 0; round < 3; round++) {
            Scenario s = liveScenario(LocalDate.of(2027, 5, 3 + round));
            HttpHeaders driver = auth(s.driver.getUser());
            HttpHeaders hostess = auth(s.hostess.getUser());
            UUID id = UUID.randomUUID();
            Map<String, Object> body = body(s.student.getId(), id, now().minusSeconds(45));
            int threads = 6;
            CountDownLatch go = new CountDownLatch(1);
            ExecutorService pool = Executors.newFixedThreadPool(threads);
            List<Future<ResponseEntity<AttendanceEventResponse>>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                HttpHeaders headers = i % 2 == 0 ? driver : hostess;
                Callable<ResponseEntity<AttendanceEventResponse>> call = () -> {
                    go.await();
                    return post(s, "boardings", body, headers);
                };
                futures.add(pool.submit(call));
            }
            go.countDown();
            List<ResponseEntity<AttendanceEventResponse>> results = new ArrayList<>();
            for (Future<ResponseEntity<AttendanceEventResponse>> f : futures) {
                results.add(f.get(60, TimeUnit.SECONDS));
            }
            pool.shutdown();

            List<Integer> statuses = results.stream().map(r -> r.getStatusCode().value()).toList();
            assertThat(statuses).as("round " + round + ": " + statuses).containsOnly(201, 200);
            assertThat(statuses.stream().filter(code -> code == 201).count()).as(statuses.toString()).isEqualTo(1);
            Long eventId = results.get(0).getBody().id();
            assertThat(results).allSatisfy(r -> assertThat(r.getBody().id()).isEqualTo(eventId));
            assertThat(rows(s)).isEqualTo(1);
            assertThat(familyNotifications(s, eventId)).isEqualTo(1);
        }
    }

    @Test
    void concurrentDifferentClientEventIds_sameStudentAndType_oneWins_othersConflict() throws Exception {
        Scenario s = liveScenario(LocalDate.of(2027, 5, 10));
        HttpHeaders hostess = auth(s.hostess.getUser());
        int threads = 4;
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        List<Future<Integer>> futures = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            Map<String, Object> body = body(s.student.getId(), UUID.randomUUID(), now().minusSeconds(30));
            futures.add(pool.submit(() -> {
                go.await();
                return restTemplate().exchange(url(s, "boardings"), HttpMethod.POST, new HttpEntity<>(body, hostess),
                        String.class).getStatusCode().value();
            }));
        }
        go.countDown();
        List<Integer> statuses = new ArrayList<>();
        for (Future<Integer> f : futures) {
            statuses.add(f.get(60, TimeUnit.SECONDS));
        }
        pool.shutdown();
        assertThat(statuses).as(statuses.toString()).containsOnly(201, 409);
        assertThat(statuses.stream().filter(code -> code == 201).count()).as(statuses.toString()).isEqualTo(1);
        assertThat(rows(s)).isEqualTo(1);
    }

    @Test
    void adminCanAlsoSendOfflineRecord() {
        Scenario s = liveScenario(LocalDate.of(2027, 5, 11));
        ResponseEntity<AttendanceEventResponse> r =
                post(s, "boardings", body(s.student.getId(), UUID.randomUUID(), now()), auth(s.admin));
        assertThat(r.getStatusCode()).isEqualTo(HttpStatus.CREATED);
    }

    @Test
    void replayOfVoidedRecord_is409_withClearMessage() {
        Scenario s = liveScenario(LocalDate.of(2027, 4, 22));
        HttpHeaders hostess = auth(s.hostess.getUser());
        UUID id = UUID.randomUUID();
        Long eventId = post(s, "boardings", body(s.student.getId(), id, now()), hostess).getBody().id();
        var event = attendanceEventRepository.findById(eventId).orElseThrow();
        event.setVoidedAt(now());
        attendanceEventRepository.save(event);

        ResponseEntity<ApiError> replay = postError(s, "boardings", body(s.student.getId(), id, now()), hostess);
        assertThat(replay.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(replay.getBody().message()).contains("yönetici düzeltmesiyle geçersiz sayılmış");
    }


    @Test
    void lateSync_afterAdminCorrection_isRejected() {
        Instant completedAt = now().minus(Duration.ofHours(1));
        Scenario s = scenario(RouteDirection.MORNING, LocalDate.of(2027, 4, 23));
        setTripState(s, TripStatus.COMPLETED, completedAt.minus(Duration.ofMinutes(50)), completedAt);
        HttpHeaders hostess = auth(s.hostess.getUser());
        // Yönetici sefer kapandıktan sonra bu öğrencinin kaydını düzeltmiş (geçersiz sayılmış kayıt).
        Long eventId = post(s, "boardings", body(s.student.getId(), UUID.randomUUID(), completedAt.minusSeconds(600)),
                hostess).getBody().id();
        var event = attendanceEventRepository.findById(eventId).orElseThrow();
        event.setVoidedAt(now());
        attendanceEventRepository.save(event);

        ResponseEntity<ApiError> late = postError(s, "absences",
                body(s.student.getId(), UUID.randomUUID(), completedAt.minusSeconds(300)), hostess);
        assertThat(late.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(late.getBody().message()).contains("yönetici tarafından düzeltilmiş");
    }

}
