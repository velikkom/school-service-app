package com.okulservisi.backend.route;

import static org.assertj.core.api.Assertions.assertThat;

import com.okulservisi.backend.auth.security.JwtService;
import com.okulservisi.backend.route.dto.request.AssignmentBulkRemoveRequest;
import com.okulservisi.backend.route.dto.request.AssignmentBulkRequest;
import com.okulservisi.backend.route.dto.request.RouteCreateRequest;
import com.okulservisi.backend.route.dto.response.AssignmentBoardRow;
import com.okulservisi.backend.route.dto.response.AssignmentBulkResponse;
import com.okulservisi.backend.route.dto.response.RouteResponse;
import com.okulservisi.backend.route.entity.RouteDirection;
import com.okulservisi.backend.route.entity.StudentRouteAssignment;
import com.okulservisi.backend.route.repository.StopRepository;
import com.okulservisi.backend.route.repository.StudentRouteAssignmentRepository;
import com.okulservisi.backend.student.entity.Student;
import com.okulservisi.backend.student.repository.StudentRepository;
import com.okulservisi.backend.support.AbstractIntegrationTest;
import com.okulservisi.backend.support.TestUsers;
import com.okulservisi.backend.user.entity.Role;
import com.okulservisi.backend.user.entity.User;
import com.okulservisi.backend.user.repository.UserRepository;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;

/** 2026-12-14: atama panosu — liste/sıralama, toplu atama (sabah/akşam ayrı), taşıma, servisten çıkarma, yetki. */
class AssignmentBoardTest extends AbstractIntegrationTest {

    @Autowired private UserRepository userRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JwtService jwtService;
    @Autowired private StudentRepository studentRepository;
    @Autowired private StudentRouteAssignmentRepository assignmentRepository;
    @Autowired private StopRepository stopRepository;

    private static final LocalDate TODAY = LocalDate.now(ZoneId.of("Europe/Istanbul"));

    private HttpHeaders auth(User user) {
        HttpHeaders headers = new HttpHeaders();
        headers.set("Authorization", "Bearer " + jwtService.generateAccessToken(user.getId(), user.getEmail(), user.getRole()));
        return headers;
    }

    private Student student(String name, String district, String neighborhood, String line) {
        Student s = new Student();
        s.setFullName(name);
        s.setBirthDate(LocalDate.of(2015, 6, 1));
        s.setActive(true);
        s.setCity("Adana");
        s.setDistrict(district);
        s.setNeighborhood(neighborhood);
        s.setAddressLine(line);
        return studentRepository.save(s);
    }

    private long route(User admin, RouteDirection direction, String prefix) {
        return restTemplate().exchange("/api/routes", HttpMethod.POST,
                new HttpEntity<>(new RouteCreateRequest(prefix + " " + UUID.randomUUID(), direction, null), auth(admin)),
                RouteResponse.class).getBody().id();
    }

    private AssignmentBulkResponse bulk(User admin, List<Long> ids, long routeId, LocalDate from) {
        ResponseEntity<AssignmentBulkResponse> r = restTemplate().exchange("/api/assignments/bulk", HttpMethod.POST,
                new HttpEntity<>(new AssignmentBulkRequest(ids, routeId, from), auth(admin)), AssignmentBulkResponse.class);
        assertThat(r.getStatusCode()).isEqualTo(HttpStatus.OK);
        return r.getBody();
    }

    private List<AssignmentBoardRow> board(User admin, RouteDirection direction, LocalDate date) {
        return Arrays.asList(restTemplate().exchange("/api/assignments/board?direction=" + direction + "&date=" + date,
                HttpMethod.GET, new HttpEntity<>(auth(admin)), AssignmentBoardRow[].class).getBody());
    }

    private AssignmentBoardRow row(List<AssignmentBoardRow> rows, Long studentId) {
        return rows.stream().filter(r -> r.studentId().equals(studentId)).findFirst().orElseThrow();
    }

    @Test
    void bulkAssign_morningAndAfternoonIndependently_skipsStudentWithoutAddress() {
        User admin = TestUsers.createUser(userRepository, passwordEncoder, Role.ADMIN, true);
        String tag = UUID.randomUUID().toString().substring(0, 6);
        Student a = student("Seyhan A " + tag, "Seyhan", "Pınar Mah. " + tag, "1. Sk. 3");
        Student b = student("Seyhan B " + tag, "Seyhan", "Pınar Mah. " + tag, "1. Sk. 3");
        Student c = student("Adressiz " + tag, null, null, null);
        long morning = route(admin, RouteDirection.MORNING, "Sabah");
        long afternoonX = route(admin, RouteDirection.AFTERNOON, "Akşam X");

        AssignmentBulkResponse m = bulk(admin, List.of(a.getId(), b.getId(), c.getId()), morning, TODAY);
        assertThat(m.doneStudentIds()).containsExactly(a.getId(), b.getId());
        assertThat(m.skipped()).extracting(AssignmentBulkResponse.Skipped::studentId).containsExactly(c.getId());
        assertThat(m.skipped().get(0).reason()).contains("Adres");

        bulk(admin, List.of(a.getId()), afternoonX, TODAY);

        List<AssignmentBoardRow> mRows = board(admin, RouteDirection.MORNING, TODAY);
        assertThat(row(mRows, a.getId()).routeId()).isEqualTo(morning);
        assertThat(row(mRows, a.getId()).stopId()).isEqualTo(row(mRows, b.getId()).stopId()); // kardeş/aynı adres
        assertThat(row(mRows, c.getId()).routeId()).isNull();
        assertThat(row(mRows, c.getId()).hasAddress()).isFalse();
        // Adresi olmayanlar sonda.
        assertThat(mRows.indexOf(row(mRows, c.getId()))).isGreaterThan(mRows.indexOf(row(mRows, a.getId())));

        List<AssignmentBoardRow> aRows = board(admin, RouteDirection.AFTERNOON, TODAY);
        assertThat(row(aRows, a.getId()).routeId()).isEqualTo(afternoonX);
        assertThat(row(aRows, b.getId()).routeId()).isNull();
    }

    @Test
    void bulkAssign_toAnotherRoute_movesStudent_closingOldAssignmentFromTomorrow() {
        User admin = TestUsers.createUser(userRepository, passwordEncoder, Role.ADMIN, true);
        Student s = student("Taşınan " + UUID.randomUUID(), "Seyhan", "Yeşilyurt Mah.", "5. Sk. 1");
        long r1 = route(admin, RouteDirection.MORNING, "R1");
        long r2 = route(admin, RouteDirection.MORNING, "R2");
        bulk(admin, List.of(s.getId()), r1, TODAY);

        // Aynı gün: yerinde değişir, R1'deki boş ev durağı silinir.
        Long oldStop = row(board(admin, RouteDirection.MORNING, TODAY), s.getId()).stopId();
        bulk(admin, List.of(s.getId()), r2, TODAY);
        assertThat(row(board(admin, RouteDirection.MORNING, TODAY), s.getId()).routeId()).isEqualTo(r2);
        assertThat(stopRepository.findById(oldStop)).isEmpty();
        assertThat(assignmentRepository.findByStudentIdAndDirection(s.getId(), RouteDirection.MORNING)).hasSize(1);

        // Yarından itibaren R1'e: bugünkü atama bugün biter, yenisi yarın başlar.
        AssignmentBulkResponse again = bulk(admin, List.of(s.getId()), r1, TODAY.plusDays(1));
        assertThat(again.doneStudentIds()).containsExactly(s.getId());
        assertThat(row(board(admin, RouteDirection.MORNING, TODAY), s.getId()).routeId()).isEqualTo(r2);
        assertThat(row(board(admin, RouteDirection.MORNING, TODAY.plusDays(1)), s.getId()).routeId()).isEqualTo(r1);

        AssignmentBulkResponse same = bulk(admin, List.of(s.getId()), r1, TODAY.plusDays(1));
        assertThat(same.skipped()).extracting(AssignmentBulkResponse.Skipped::reason).containsExactly("Zaten bu güzergâhta.");
    }

    @Test
    void bulkRemove_deletesSameDayAssignment_andEndsOlderOne() {
        User admin = TestUsers.createUser(userRepository, passwordEncoder, Role.ADMIN, true);
        Student today = student("Bugün " + UUID.randomUUID(), "Seyhan", "Gürselpaşa Mah.", "7. Sk.");
        Student older = student("Eski " + UUID.randomUUID(), "Seyhan", "Gürselpaşa Mah.", "8. Sk.");
        long r = route(admin, RouteDirection.MORNING, "R");
        bulk(admin, List.of(today.getId()), r, TODAY);
        bulk(admin, List.of(older.getId()), r, TODAY.minusDays(10));

        ResponseEntity<AssignmentBulkResponse> res = restTemplate().exchange("/api/assignments/bulk-remove", HttpMethod.POST,
                new HttpEntity<>(new AssignmentBulkRemoveRequest(List.of(today.getId(), older.getId()),
                        RouteDirection.MORNING, TODAY), auth(admin)), AssignmentBulkResponse.class);

        assertThat(res.getBody().doneStudentIds()).containsExactly(today.getId(), older.getId());
        assertThat(assignmentRepository.findByStudentIdAndDirection(today.getId(), RouteDirection.MORNING)).isEmpty();
        List<StudentRouteAssignment> kept = assignmentRepository.findByStudentIdAndDirection(older.getId(), RouteDirection.MORNING);
        assertThat(kept).singleElement().extracting(StudentRouteAssignment::getValidTo).isEqualTo(TODAY.minusDays(1));
        assertThat(row(board(admin, RouteDirection.MORNING, TODAY), older.getId()).routeId()).isNull();
    }

    @Test
    void boardAndBulk_areAdminOnly() {
        User parent = TestUsers.createUser(userRepository, passwordEncoder, Role.PARENT, true);
        ResponseEntity<String> r = restTemplate().exchange("/api/assignments/board?direction=MORNING", HttpMethod.GET,
                new HttpEntity<>(auth(parent)), String.class);
        assertThat(r.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        ResponseEntity<String> b = restTemplate().exchange("/api/assignments/bulk", HttpMethod.POST,
                new HttpEntity<>(new AssignmentBulkRequest(List.of(1L), 1L, TODAY), auth(parent)), String.class);
        assertThat(b.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    }
}
