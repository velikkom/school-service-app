package com.okulservisi.backend.route;

import static org.assertj.core.api.Assertions.assertThat;

import com.okulservisi.backend.auth.security.JwtService;
import com.okulservisi.backend.route.dto.request.AssignmentCreateRequest;
import com.okulservisi.backend.route.dto.request.AssignmentUpdateRequest;
import com.okulservisi.backend.route.dto.request.RouteCreateRequest;
import com.okulservisi.backend.route.dto.request.StopCreateRequest;
import com.okulservisi.backend.route.dto.request.StopOrderRequest;
import com.okulservisi.backend.route.dto.response.AssignmentResponse;
import com.okulservisi.backend.route.dto.response.RouteResponse;
import com.okulservisi.backend.route.dto.response.StopResponse;
import com.okulservisi.backend.route.entity.RouteDirection;
import com.okulservisi.backend.route.entity.StopKind;
import com.okulservisi.backend.route.repository.StopRepository;
import com.okulservisi.backend.student.dto.request.StudentUpdateRequest;
import com.okulservisi.backend.student.entity.Student;
import com.okulservisi.backend.student.repository.StudentRepository;
import com.okulservisi.backend.support.AbstractIntegrationTest;
import com.okulservisi.backend.support.TestUsers;
import com.okulservisi.backend.user.entity.Role;
import com.okulservisi.backend.user.entity.User;
import com.okulservisi.backend.user.repository.UserRepository;
import java.time.LocalDate;
import java.time.LocalTime;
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

/** V20 (2026-12-13): öğrencinin evi kendi durağıdır — otomatik ev durağı, kardeş paylaşımı, taşıma, sıralama. */
class HomeStopTest extends AbstractIntegrationTest {

    @Autowired private UserRepository userRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JwtService jwtService;
    @Autowired private StudentRepository studentRepository;
    @Autowired private StopRepository stopRepository;

    private static final LocalDate TODAY = LocalDate.now(ZoneId.of("Europe/Istanbul"));

    private HttpHeaders auth(User user) {
        HttpHeaders headers = new HttpHeaders();
        headers.set("Authorization", "Bearer " + jwtService.generateAccessToken(user.getId(), user.getEmail(), user.getRole()));
        return headers;
    }

    private Student student(String name, String neighborhood, String line) {
        Student s = new Student();
        s.setFullName(name);
        s.setBirthDate(LocalDate.of(2015, 6, 1));
        s.setActive(true);
        s.setCity("İstanbul");
        s.setDistrict("Kadıköy");
        s.setNeighborhood(neighborhood);
        s.setAddressLine(line);
        return studentRepository.save(s);
    }

    private long route(User admin, RouteDirection direction) {
        return restTemplate().exchange("/api/routes", HttpMethod.POST,
                new HttpEntity<>(new RouteCreateRequest("Ev Durağı " + UUID.randomUUID(), direction, null), auth(admin)),
                RouteResponse.class).getBody().id();
    }

    private ResponseEntity<AssignmentResponse> assign(User admin, long studentId, long routeId) {
        return restTemplate().exchange("/api/assignments", HttpMethod.POST, new HttpEntity<>(
                new AssignmentCreateRequest(studentId, routeId, null, RouteDirection.MORNING, TODAY, null), auth(admin)),
                AssignmentResponse.class);
    }

    private List<StopResponse> stops(User admin, long routeId) {
        return Arrays.asList(restTemplate().exchange("/api/routes/" + routeId + "/stops", HttpMethod.GET,
                new HttpEntity<>(auth(admin)), StopResponse[].class).getBody());
    }

    @Test
    void assignmentWithoutStop_createsHomeStop_siblingsShareIt_andListShowsStudents() {
        User admin = TestUsers.createUser(userRepository, passwordEncoder, Role.ADMIN, true);
        long routeId = route(admin, RouteDirection.MORNING);
        Student ayse = student("Ayşe Kardeş", "Moda Mah.", "Lale Sk. No:5");
        Student ali = student("Ali Kardeş", "moda mah.", "  Lale  Sk. No:5 ");
        Student can = student("Can Komşu", "Moda Mah.", "Gül Sk. No:9");

        ResponseEntity<AssignmentResponse> a1 = assign(admin, ayse.getId(), routeId);
        ResponseEntity<AssignmentResponse> a2 = assign(admin, ali.getId(), routeId);
        ResponseEntity<AssignmentResponse> a3 = assign(admin, can.getId(), routeId);

        assertThat(a1.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(a2.getBody().stopId()).isEqualTo(a1.getBody().stopId());
        assertThat(a3.getBody().stopId()).isNotEqualTo(a1.getBody().stopId());

        List<StopResponse> list = stops(admin, routeId);
        assertThat(list).hasSize(2);
        StopResponse first = list.get(0);
        assertThat(first.kind()).isEqualTo(StopKind.HOME);
        assertThat(first.sequenceNo()).isEqualTo(1);
        assertThat(first.plannedTime()).isEqualTo(LocalTime.of(7, 0));
        assertThat(first.name()).isEqualTo("Moda Mah. – Lale Sk. No:5");
        assertThat(first.addressText()).contains("Lale Sk. No:5", "Kadıköy/İstanbul");
        assertThat(first.students()).extracting(StopResponse.StopStudentResponse::fullName)
                .containsExactly("Ali Kardeş", "Ayşe Kardeş");
        assertThat(list.get(1).sequenceNo()).isEqualTo(2);
        assertThat(list.get(1).plannedTime()).isEqualTo(LocalTime.of(7, 5));
    }

    @Test
    void studentWithoutAddress_cannotBeAssignedWithoutStop() {
        User admin = TestUsers.createUser(userRepository, passwordEncoder, Role.ADMIN, true);
        long routeId = route(admin, RouteDirection.MORNING);
        Student s = student("Adressiz Öğrenci", null, null);

        ResponseEntity<String> response = restTemplate().exchange("/api/assignments", HttpMethod.POST, new HttpEntity<>(
                new AssignmentCreateRequest(s.getId(), routeId, null, RouteDirection.MORNING, TODAY, null), auth(admin)),
                String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).contains("adres");
        assertThat(stops(admin, routeId)).isEmpty();
    }

    @Test
    void addressChange_movesStudentToNewHomeStop_andDeletesEmptyOldStop() {
        User admin = TestUsers.createUser(userRepository, passwordEncoder, Role.ADMIN, true);
        long routeId = route(admin, RouteDirection.MORNING);
        Student s = student("Taşınan Öğrenci", "Moda Mah.", "Eski Sk. 1");
        long oldStopId = assign(admin, s.getId(), routeId).getBody().stopId();

        ResponseEntity<String> update = restTemplate().exchange("/api/students/" + s.getId(), HttpMethod.PATCH,
                new HttpEntity<>(new StudentUpdateRequest(null, null, null, null, null, null, null, "Caferağa Mah.",
                        "Yeni Sk. 2"), auth(admin)), String.class);
        assertThat(update.getStatusCode()).isEqualTo(HttpStatus.OK);

        List<StopResponse> list = stops(admin, routeId);
        assertThat(list).hasSize(1);
        assertThat(list.get(0).id()).isNotEqualTo(oldStopId);
        assertThat(list.get(0).name()).isEqualTo("Caferağa Mah. – Yeni Sk. 2");
        assertThat(list.get(0).students()).extracting(StopResponse.StopStudentResponse::studentId).containsExactly(s.getId());
        assertThat(stopRepository.findById(oldStopId)).isEmpty();
    }

    @Test
    void switchingToManualStop_releasesHomeStop_andBackAgain() {
        User admin = TestUsers.createUser(userRepository, passwordEncoder, Role.ADMIN, true);
        long routeId = route(admin, RouteDirection.MORNING);
        long manualId = restTemplate().exchange("/api/routes/" + routeId + "/stops", HttpMethod.POST,
                new HttpEntity<>(new StopCreateRequest("Okul kapısı", 1, LocalTime.of(7, 30), null, null, null), auth(admin)),
                StopResponse.class).getBody().id();
        Student s = student("Gidip Gelen", "Moda Mah.", "Lale Sk. 7");
        AssignmentResponse a = assign(admin, s.getId(), routeId).getBody();
        long homeId = a.stopId();

        restTemplate().exchange("/api/assignments/" + a.id(), HttpMethod.PATCH, new HttpEntity<>(
                new AssignmentUpdateRequest(null, manualId, null, null, null), auth(admin)), AssignmentResponse.class);
        assertThat(stopRepository.findById(homeId)).isEmpty();
        assertThat(stopRepository.findById(manualId)).isPresent();

        AssignmentResponse back = restTemplate().exchange("/api/assignments/" + a.id(), HttpMethod.PATCH, new HttpEntity<>(
                new AssignmentUpdateRequest(null, null, null, null, null, true), auth(admin)), AssignmentResponse.class).getBody();
        assertThat(stopRepository.findById(back.stopId()).orElseThrow().getKind()).isEqualTo(StopKind.HOME);
        assertThat(stopRepository.findById(manualId)).isPresent();
    }

    @Test
    void reorder_renumbersAllStops() {
        User admin = TestUsers.createUser(userRepository, passwordEncoder, Role.ADMIN, true);
        long routeId = route(admin, RouteDirection.MORNING);
        long s1 = assign(admin, student("Bir", "A Mah.", "1 Sk.").getId(), routeId).getBody().stopId();
        long s2 = assign(admin, student("İki", "B Mah.", "2 Sk.").getId(), routeId).getBody().stopId();
        long s3 = assign(admin, student("Üç", "C Mah.", "3 Sk.").getId(), routeId).getBody().stopId();

        ResponseEntity<StopResponse[]> response = restTemplate().exchange("/api/routes/" + routeId + "/stops/order",
                HttpMethod.PUT, new HttpEntity<>(new StopOrderRequest(List.of(s3, s1, s2)), auth(admin)), StopResponse[].class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(Arrays.stream(response.getBody()).map(StopResponse::id)).containsExactly(s3, s1, s2);
        assertThat(Arrays.stream(response.getBody()).map(StopResponse::sequenceNo)).containsExactly(1, 2, 3);

        ResponseEntity<String> partial = restTemplate().exchange("/api/routes/" + routeId + "/stops/order",
                HttpMethod.PUT, new HttpEntity<>(new StopOrderRequest(List.of(s1, s2)), auth(admin)), String.class);
        assertThat(partial.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }
}
