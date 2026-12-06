package com.okulservisi.backend.attendance;

import static org.assertj.core.api.Assertions.assertThat;

import com.okulservisi.backend.attendance.dto.request.AbsenceRequest;
import com.okulservisi.backend.attendance.dto.request.AttendanceCorrectionCreateRequest;
import com.okulservisi.backend.attendance.dto.request.BoardingRequest;
import com.okulservisi.backend.attendance.dto.request.DropoffRequest;
import com.okulservisi.backend.attendance.dto.response.RosterStatus;
import com.okulservisi.backend.attendance.entity.AttendanceEvent;
import com.okulservisi.backend.attendance.entity.AttendanceEventType;
import com.okulservisi.backend.attendance.repository.AttendanceEventRepository;
import com.okulservisi.backend.route.entity.RouteDirection;
import com.okulservisi.backend.student.entity.Student;
import com.okulservisi.backend.support.AbstractOperationsTest;
import com.okulservisi.backend.trip.entity.Trip;
import com.okulservisi.backend.trip.entity.TripStatus;
import com.okulservisi.backend.user.entity.User;
import java.time.Instant;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Güvenlik denetimi Y-3 / O-1: görevli yalnızca ATANDIĞI ve DEVAM EDEN seferde, o seferin yolcu listesindeki
 * (aynı hat, yön ve tarih için geçerli atama) öğrenci için yoklama yazabilir; reddedilen yazma veritabanını
 * değiştirmez; uygunsuz bir satır okuma yetkisi doğurmaz; aynı sınır düzeltme taleplerinde de geçerlidir.
 */
class AttendanceAuthorizationBoundaryTest extends AbstractOperationsTest {

    @Autowired private AttendanceEventRepository attendanceEventRepository;
    @Autowired private JdbcTemplate jdbcTemplate;

    private HttpStatus post(String url, Object body, User as) {
        return HttpStatus.valueOf(restTemplate().exchange(url, HttpMethod.POST, new HttpEntity<>(body, auth(as)), String.class)
                .getStatusCode().value());
    }

    private String events(Scenario s) {
        return "/api/trips/" + s.trip.id() + "/attendance-events";
    }

    private long eventRows(Long tripId) {
        return jdbcTemplate.queryForObject("select count(*) from attendance_event where trip_id = ?", Long.class, tripId);
    }

    private long correctionRows(Long tripId) {
        return jdbcTemplate.queryForObject("select count(*) from attendance_correction_request where trip_id = ?", Long.class, tripId);
    }

    @Test
    void driverAndHostess_canRecordForRosterStudentOnInProgressTrip() {
        Scenario s = scenario(RouteDirection.MORNING, LocalDate.of(2027, 1, 4));
        markInProgress(s);

        assertThat(post(events(s) + "/boardings", new BoardingRequest(s.student.getId()), s.driver.getUser())).isEqualTo(HttpStatus.OK);
        assertThat(post(events(s) + "/dropoffs", new DropoffRequest(s.student.getId()), s.hostess.getUser())).isEqualTo(HttpStatus.OK);
        assertThat(eventRows(s.trip.id())).isEqualTo(2);
    }

    @Test
    void studentNotOnRoster_isRejectedForDriverAndHostess_andNothingIsWritten() {
        Scenario s = scenario(RouteDirection.MORNING, LocalDate.of(2027, 1, 5));
        markInProgress(s);
        Student stranger = student("Listede Olmayan", null);

        for (User staff : new User[] {s.driver.getUser(), s.hostess.getUser()}) {
            assertThat(post(events(s) + "/boardings", new BoardingRequest(stranger.getId()), staff)).isEqualTo(HttpStatus.NOT_FOUND);
            assertThat(post(events(s) + "/absences", new AbsenceRequest(stranger.getId(), null), staff)).isEqualTo(HttpStatus.NOT_FOUND);
            assertThat(post(events(s) + "/dropoffs", new DropoffRequest(stranger.getId()), staff)).isEqualTo(HttpStatus.NOT_FOUND);
        }
        assertThat(post(events(s) + "/boardings", new BoardingRequest(Long.MAX_VALUE), s.driver.getUser())).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(eventRows(s.trip.id())).isZero();
    }

    @Test
    void expiredOrOtherDirectionAssignment_isNotOnRoster() {
        Scenario s = scenario(RouteDirection.MORNING, LocalDate.of(2027, 1, 6));
        markInProgress(s);
        Student expired = student("Ataması Bitmiş", null);
        assign(expired, s.stop1, LocalDate.of(2026, 9, 1), LocalDate.of(2027, 1, 5));
        Student otherRoute = student("Başka Yön", null);
        assign(otherRoute, stop(route(RouteDirection.AFTERNOON), 1), LocalDate.of(2026, 9, 1), null);

        assertThat(post(events(s) + "/boardings", new BoardingRequest(expired.getId()), s.driver.getUser())).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(post(events(s) + "/boardings", new BoardingRequest(otherRoute.getId()), s.hostess.getUser())).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(eventRows(s.trip.id())).isZero();
    }

    @Test
    void tripNotInProgress_isRejectedWith409_andNothingIsWritten() {
        Scenario planned = scenario(RouteDirection.MORNING, LocalDate.of(2027, 1, 7));
        assertThat(post(events(planned) + "/boardings", new BoardingRequest(planned.student.getId()), planned.driver.getUser()))
                .isEqualTo(HttpStatus.CONFLICT);

        Scenario done = scenario(RouteDirection.MORNING, LocalDate.of(2027, 1, 8));
        Trip trip = tripRepository.findById(done.trip.id()).orElseThrow();
        trip.setStatus(TripStatus.COMPLETED);
        tripRepository.save(trip);
        assertThat(post(events(done) + "/absences", new AbsenceRequest(done.student.getId(), null), done.hostess.getUser()))
                .isEqualTo(HttpStatus.CONFLICT);

        assertThat(eventRows(planned.trip.id()) + eventRows(done.trip.id())).isZero();
    }

    @Test
    void staffNotAssignedToTrip_gets404_andNothingIsWritten() {
        Scenario s = scenario(RouteDirection.MORNING, LocalDate.of(2027, 1, 11));
        markInProgress(s);
        User otherDriver = driver().getUser();
        User otherHostess = hostess().getUser();

        assertThat(post(events(s) + "/boardings", new BoardingRequest(s.student.getId()), otherDriver)).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(post(events(s) + "/boardings", new BoardingRequest(s.student.getId()), otherHostess)).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(eventRows(s.trip.id())).isZero();
    }

    @Test
    void improperExistingRow_doesNotGrantStaffReadAccess() {
        Scenario s = scenario(RouteDirection.MORNING, LocalDate.of(2027, 1, 12));
        Student stranger = student("Uygunsuz Kayıt", null);
        // Eski sürümde oluşabilmiş uygunsuz satır: öğrenci bu seferin yolcu listesinde değil.
        AttendanceEvent improper = new AttendanceEvent();
        improper.setTrip(tripRepository.findById(s.trip.id()).orElseThrow());
        improper.setStudent(stranger);
        improper.setEventType(AttendanceEventType.BOARDING);
        improper.setRecordedAt(Instant.now());
        improper.setRecordedBy(s.driver.getUser());
        attendanceEventRepository.save(improper);

        for (User staff : new User[] {s.driver.getUser(), s.hostess.getUser()}) {
            ResponseEntity<String> read = restTemplate().exchange("/api/students/" + stranger.getId() + "/attendance",
                    HttpMethod.GET, new HttpEntity<>(auth(staff)), String.class);
            assertThat(read.getStatusCode().value()).isIn(200, 404);
            if (read.getStatusCode().value() == 200) {
                assertThat(read.getBody()).doesNotContain("\"tripId\":" + s.trip.id());
            }
        }
        // ADMIN görmeye devam eder (denetim için).
        ResponseEntity<String> adminRead = restTemplate().exchange("/api/students/" + stranger.getId() + "/attendance",
                HttpMethod.GET, new HttpEntity<>(auth(s.admin)), String.class);
        assertThat(adminRead.getBody()).contains("\"tripId\":" + s.trip.id());
    }

    @Test
    void staffCorrectionRequest_requiresRosterStudent_pastTripCorrectionStillWorks() {
        Scenario s = scenario(RouteDirection.MORNING, LocalDate.of(2027, 1, 13));
        markInProgress(s);
        post(events(s) + "/absences", new AbsenceRequest(s.student.getId(), null), s.driver.getUser());
        Trip trip = tripRepository.findById(s.trip.id()).orElseThrow();
        trip.setStatus(TripStatus.COMPLETED);
        tripRepository.save(trip);
        Student stranger = student("Düzeltme Dışı", null);

        assertThat(post("/api/attendance-corrections", new AttendanceCorrectionCreateRequest(s.trip.id(), stranger.getId(),
                RosterStatus.BOARDED, "Bindi"), s.hostess.getUser())).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(correctionRows(s.trip.id())).isZero();

        // Meşru akış: tamamlanmış seferde listedeki öğrenci için düzeltme talebi açılabilir.
        assertThat(post("/api/attendance-corrections", new AttendanceCorrectionCreateRequest(s.trip.id(), s.student.getId(),
                RosterStatus.BOARDED, "Aslında bindi"), s.driver.getUser())).isEqualTo(HttpStatus.CREATED);
        assertThat(correctionRows(s.trip.id())).isEqualTo(1);
    }
}
