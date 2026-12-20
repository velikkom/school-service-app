package com.okulservisi.backend.tracking;

import static org.assertj.core.api.Assertions.assertThat;

import com.okulservisi.backend.attendance.dto.request.AbsenceRequest;
import com.okulservisi.backend.attendance.dto.request.BoardingRequest;
import com.okulservisi.backend.parent.entity.Parent;
import com.okulservisi.backend.route.entity.RouteDirection;
import com.okulservisi.backend.route.entity.Stop;
import com.okulservisi.backend.student.entity.Student;
import com.okulservisi.backend.support.AbstractOperationsTest;
import com.okulservisi.backend.tracking.dto.response.LocationBatchResponse;
import com.okulservisi.backend.user.entity.User;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Sprint 8 — docs/API.md §28 yaklaşma (APPROACH, {@code trip:{id}:approach:{studentId}}): araç (a) öğrencinin
 * durağından bir önceki durağa ≤ 100 m VEYA (b) kendi durağına ≤ 400 m. §16 tekli ve toplu konum uçlarında
 * değerlendirilir; toplu uçta yalnız en yeni nokta ve 2 dakikadan yeniyse. Durak merkezi (41.000000, 29.000000);
 * 0.002° enlem ≈ 222 m (yakın), 0.0054° ≈ 600 m, 0.02° ≈ 2.2 km (uzak).
 */
class TripApproachNotificationTest extends AbstractOperationsTest {

    private static final double STOP_LAT = 41.0;
    private static final double STOP_LNG = 29.0;
    private static final double NEAR_LAT = 41.002;
    private static final double SIX_HUNDRED_M_LAT = 41.0054;
    private static final double FAR_LAT = 41.02;

    @Autowired private JdbcTemplate jdbcTemplate;

    private Stop withCoords(Stop stop, double lat, double lng) {
        stop.setLatitude(BigDecimal.valueOf(lat).setScale(6));
        stop.setLongitude(BigDecimal.valueOf(lng).setScale(6));
        stopRepository.save(stop);
        // Kaydedilen (merge) kopyanın route'u tembel proxy; fixture yardımcıları (assign) için asıl nesne döner.
        return stop;
    }

    private Scenario live(RouteDirection direction, LocalDate date, boolean stopCoords) {
        Scenario s = scenario(direction, date);
        if (stopCoords) {
            s.stop1 = withCoords(s.stop1, STOP_LAT, STOP_LNG);
        }
        markInProgress(s);
        return s;
    }

    private static Map<String, Object> point(double lat, double lng, Instant recordedAt) {
        Map<String, Object> p = new HashMap<>();
        p.put("lat", lat);
        p.put("lng", lng);
        p.put("recordedAt", recordedAt.truncatedTo(ChronoUnit.MILLIS).toString());
        return p;
    }

    private ResponseEntity<String> single(Scenario s, double lat, double lng, Instant recordedAt) {
        return restTemplate().exchange("/api/tracking/trips/" + s.trip.id() + "/locations", HttpMethod.POST,
                new HttpEntity<>(point(lat, lng, recordedAt), auth(s.driver.getUser())), String.class);
    }

    private ResponseEntity<LocationBatchResponse> batch(Scenario s, List<Map<String, Object>> points) {
        return restTemplate().exchange("/api/tracking/trips/" + s.trip.id() + "/locations/batch", HttpMethod.POST,
                new HttpEntity<>(Map.of("points", points), auth(s.driver.getUser())), LocationBatchResponse.class);
    }

    private String key(Scenario s, Student student) {
        return "trip:" + s.trip.id() + ":approach:" + student.getId();
    }

    private long approachRows(User user) {
        return jdbcTemplate.queryForObject("select count(*) from notification where recipient_user_id = ? "
                + "and category = 'APPROACH'", Long.class, user.getId());
    }

    private int locationRows(Scenario s) {
        return jdbcTemplate.queryForObject("select count(*) from vehicle_location where trip_id = ?", Integer.class,
                s.trip.id());
    }

    private Instant ago(long seconds) {
        return Instant.now().minusSeconds(seconds);
    }

    @Test
    void single_within400mOfOwnStop_notifiesOnlyThatStudentsFamily_once() {
        LocalDate date = LocalDate.of(2026, 10, 5);
        Scenario s = live(RouteDirection.MORNING, date, true);
        // Aynı seferde uzak duraklı ikinci öğrenci + velisi: bildirim almaz.
        Student farStudent = student("Uzak " + UUID.randomUUID().toString().substring(0, 6), null);
        assign(farStudent, withCoords(s.stop2, 41.05, 29.0), date.minusDays(10), null);
        Parent farParent = parentOf(farStudent);

        assertThat(single(s, NEAR_LAT, STOP_LNG, ago(30)).getStatusCode()).isEqualTo(HttpStatus.OK);

        String k = key(s, s.student);
        assertThat(notificationCount(s.parentUser, k)).isEqualTo(1);
        assertThat(notificationCount(s.studentUser, k)).isEqualTo(1);
        assertThat(notificationCount(s.driver.getUser(), k)).isZero();
        assertThat(notificationCount(s.hostess.getUser(), k)).isZero();
        assertThat(notificationCount(farParent.getUser(), key(s, farStudent))).isZero();
        assertThat(approachRows(farParent.getUser())).isZero();

        Map<String, Object> row = jdbcTemplate.queryForMap("select title, category, link, body from notification "
                + "where recipient_user_id = ? and event_key = ?", s.parentUser.getId(), k);
        assertThat(row.get("category")).isEqualTo("APPROACH");
        assertThat(row.get("link")).isEqualTo("/servisim");
        assertThat(row.get("title")).isEqualTo("Servis yaklaşıyor");
        assertThat((String) row.get("body")).contains(s.student.getFullName()).contains(s.route.getName());

        // Yeni konumlar (yine yakın): tekrar bildirim yok.
        assertThat(single(s, NEAR_LAT - 0.001, STOP_LNG, ago(20)).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(single(s, STOP_LAT, STOP_LNG, ago(10)).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(notificationCount(s.parentUser, k)).isEqualTo(1);
        assertThat(notificationCount(s.studentUser, k)).isEqualTo(1);
        assertThat(locationRows(s)).isEqualTo(3);
    }

    @Test
    void single_farFromOwnStop_noNotification_locationStillWritten() {
        Scenario s = live(RouteDirection.MORNING, LocalDate.of(2026, 10, 6), true);
        assertThat(single(s, FAR_LAT, STOP_LNG, ago(15)).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(notificationCount(s.parentUser, key(s, s.student))).isZero();
        assertThat(approachRows(s.studentUser)).isZero();
        assertThat(locationRows(s)).isEqualTo(1);
    }

    @Test
    void single_stopWithoutCoordinates_noNotification_locationStillWritten() {
        Scenario s = live(RouteDirection.MORNING, LocalDate.of(2026, 10, 7), false);
        // Durak konumu yok: araç "tam üstünde" olsa bile olay yok.
        assertThat(single(s, STOP_LAT, STOP_LNG, ago(15)).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(approachRows(s.parentUser)).isZero();
        assertThat(locationRows(s)).isEqualTo(1);
    }

    @Test
    void morning_boardedOrAbsentStudentsAreSkipped() {
        LocalDate date = LocalDate.of(2026, 10, 8);
        Scenario s = live(RouteDirection.MORNING, date, true);
        Student absent = student("Yok " + UUID.randomUUID().toString().substring(0, 6), null);
        assign(absent, s.stop1, date.minusDays(10), null);
        Parent absentParent = parentOf(absent);
        String base = "/api/trips/" + s.trip.id() + "/attendance-events";
        assertThat(restTemplate().exchange(base + "/boardings", HttpMethod.POST,
                new HttpEntity<>(new BoardingRequest(s.student.getId()), auth(s.hostess.getUser())), String.class)
                .getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(restTemplate().exchange(base + "/absences", HttpMethod.POST,
                new HttpEntity<>(new AbsenceRequest(absent.getId(), null), auth(s.hostess.getUser())), String.class)
                .getStatusCode()).isEqualTo(HttpStatus.OK);

        assertThat(single(s, NEAR_LAT, STOP_LNG, ago(15)).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(notificationCount(s.parentUser, key(s, s.student))).as("BOARDING'i olan atlanır").isZero();
        assertThat(notificationCount(absentParent.getUser(), key(s, absent))).as("ABSENCE'ı olan atlanır").isZero();
    }

    @Test
    void afternoon_boardedButNotDroppedStudentIsNotified() {
        Scenario s = live(RouteDirection.AFTERNOON, LocalDate.of(2026, 10, 9), true);
        assertThat(restTemplate().exchange("/api/trips/" + s.trip.id() + "/attendance-events/boardings",
                HttpMethod.POST, new HttpEntity<>(new BoardingRequest(s.student.getId()), auth(s.driver.getUser())),
                String.class).getStatusCode()).isEqualTo(HttpStatus.OK);

        assertThat(single(s, NEAR_LAT, STOP_LNG, ago(15)).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(notificationCount(s.parentUser, key(s, s.student))).isEqualTo(1);
        assertThat(notificationCount(s.studentUser, key(s, s.student))).isEqualTo(1);
    }

    @Test
    void batch_evaluatesOnlyNewestPoint_andOnlyWhenFresherThan2Minutes() {
        Scenario s = live(RouteDirection.MORNING, LocalDate.of(2026, 10, 12), true);
        String k = key(s, s.student);

        // En yeni nokta yakın ama 5 dk eski: kayıt edilir, bildirim yok.
        ResponseEntity<LocationBatchResponse> stale = batch(s, List.of(
                point(FAR_LAT, STOP_LNG, ago(400)), point(NEAR_LAT, STOP_LNG, ago(300))));
        assertThat(stale.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(stale.getBody().accepted()).isEqualTo(2);
        assertThat(notificationCount(s.parentUser, k)).isZero();

        // Yakın nokta taze ama en yeni değil (en yeni uzak): bildirim yok.
        ResponseEntity<LocationBatchResponse> olderNear = batch(s, List.of(
                point(FAR_LAT, STOP_LNG, ago(5)), point(NEAR_LAT, STOP_LNG, ago(60))));
        assertThat(olderNear.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(notificationCount(s.parentUser, k)).isZero();

        // En yeni nokta taze ve yakın: bildirim (bir kez).
        ResponseEntity<LocationBatchResponse> fresh = batch(s, List.of(
                point(FAR_LAT, STOP_LNG, ago(4)), point(NEAR_LAT, STOP_LNG, ago(2))));
        assertThat(fresh.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(notificationCount(s.parentUser, k)).isEqualTo(1);
        assertThat(notificationCount(s.studentUser, k)).isEqualTo(1);

        // Yeni bir yakın nokta daha: anahtar aynı, yine bir kez.
        assertThat(batch(s, List.of(point(NEAR_LAT, STOP_LNG, ago(1)))).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(notificationCount(s.parentUser, k)).isEqualTo(1);
        assertThat(locationRows(s)).isEqualTo(7);
    }

    @Test
    void vehicleAtPreviousStop_notifiesNextStopsFamily() {
        LocalDate date = LocalDate.of(2026, 10, 13);
        Scenario s = live(RouteDirection.MORNING, date, true); // stop1 (sıra 1) = (41.0, 29.0)
        Student next = student("Sonraki " + UUID.randomUUID().toString().substring(0, 6), null);
        assign(next, withCoords(s.stop2, 41.03, STOP_LNG), date.minusDays(10), null); // ≈ 3.3 km uzakta
        Parent nextParent = parentOf(next);

        // Araç önceki durağın (stop1) ~55 m yakınında: stop2 öğrencisinin ailesi (a) kuralıyla bilgilenir.
        assertThat(single(s, STOP_LAT + 0.0005, STOP_LNG, ago(10)).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(notificationCount(nextParent.getUser(), key(s, next))).isEqualTo(1);
        // stop1 öğrencisi kendi durağında (b): o da bilgilenir.
        assertThat(notificationCount(s.parentUser, key(s, s.student))).isEqualTo(1);
    }

    @Test
    void sixHundredMetersFromOwnStop_previousStopFar_noNotification() {
        LocalDate date = LocalDate.of(2026, 10, 14);
        Scenario s = live(RouteDirection.MORNING, date, false);
        s.stop1 = withCoords(s.stop1, 41.05, STOP_LNG); // önceki durak ≈ 5 km uzakta
        Student second = student("İkinci " + UUID.randomUUID().toString().substring(0, 6), null);
        assign(second, withCoords(s.stop2, STOP_LAT, STOP_LNG), date.minusDays(10), null);
        Parent secondParent = parentOf(second);

        assertThat(single(s, SIX_HUNDRED_M_LAT, STOP_LNG, ago(10)).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(notificationCount(secondParent.getUser(), key(s, second))).isZero();
        assertThat(approachRows(secondParent.getUser())).isZero();
        assertThat(approachRows(s.parentUser)).isZero();
        assertThat(locationRows(s)).isEqualTo(1);
    }
}
