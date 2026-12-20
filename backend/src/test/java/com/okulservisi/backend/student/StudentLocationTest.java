package com.okulservisi.backend.student;

import static org.assertj.core.api.Assertions.assertThat;

import com.okulservisi.backend.auth.security.JwtService;
import com.okulservisi.backend.common.web.ApiError;
import com.okulservisi.backend.route.dto.request.AssignmentBulkRequest;
import com.okulservisi.backend.route.dto.request.RouteCreateRequest;
import com.okulservisi.backend.route.dto.response.AssignmentBoardRow;
import com.okulservisi.backend.route.dto.response.AssignmentBulkResponse;
import com.okulservisi.backend.route.dto.response.RouteResponse;
import com.okulservisi.backend.route.dto.response.StopResponse;
import com.okulservisi.backend.route.entity.RouteDirection;
import com.okulservisi.backend.route.entity.Stop;
import com.okulservisi.backend.route.entity.StopKind;
import com.okulservisi.backend.route.repository.StopRepository;
import com.okulservisi.backend.student.dto.request.StudentCreateRequest;
import com.okulservisi.backend.student.dto.request.StudentUpdateRequest;
import com.okulservisi.backend.student.dto.response.StudentResponse;
import com.okulservisi.backend.student.entity.Student;
import com.okulservisi.backend.student.repository.StudentRepository;
import com.okulservisi.backend.support.AbstractIntegrationTest;
import com.okulservisi.backend.support.TestUsers;
import com.okulservisi.backend.user.entity.Role;
import com.okulservisi.backend.user.entity.User;
import com.okulservisi.backend.user.repository.UserRepository;
import java.math.BigDecimal;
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

/**
 * V24 (Sprint 7, 2026-12-20) — docs/API.md §3/§8: öğrencinin ev konumu ({@code latitude}/{@code longitude}, ikisi
 * birlikte; PATCH'te {@code clearLocation}), ev durağına konum aktarımı ve panoda {@code hasLocation}.
 */
class StudentLocationTest extends AbstractIntegrationTest {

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

    private User admin() {
        return TestUsers.createUser(userRepository, passwordEncoder, Role.ADMIN, true);
    }

    private static StudentCreateRequest createReq(String name, String neighborhood, String line, BigDecimal lat,
            BigDecimal lng) {
        return new StudentCreateRequest(name, LocalDate.of(2015, 6, 1), null, null, "3-A", "İzmir", "Bornova",
                neighborhood, line, lat, lng);
    }

    private static StudentUpdateRequest location(BigDecimal lat, BigDecimal lng, Boolean clear) {
        return new StudentUpdateRequest(null, null, null, null, null, null, null, null, null, lat, lng, clear);
    }

    private <T> ResponseEntity<T> create(User admin, StudentCreateRequest request, Class<T> type) {
        return restTemplate().exchange("/api/students", HttpMethod.POST, new HttpEntity<>(request, auth(admin)), type);
    }

    private <T> ResponseEntity<T> patch(User admin, long id, StudentUpdateRequest request, Class<T> type) {
        return restTemplate().exchange("/api/students/" + id, HttpMethod.PATCH, new HttpEntity<>(request, auth(admin)),
                type);
    }

    private StudentResponse get(User admin, long id) {
        return restTemplate().exchange("/api/students/" + id, HttpMethod.GET, new HttpEntity<>(auth(admin)),
                StudentResponse.class).getBody();
    }

    private long route(User admin, RouteDirection direction) {
        return restTemplate().exchange("/api/routes", HttpMethod.POST,
                new HttpEntity<>(new RouteCreateRequest("Konum Hat " + UUID.randomUUID(), direction, null), auth(admin)),
                RouteResponse.class).getBody().id();
    }

    private AssignmentBulkResponse bulk(User admin, List<Long> ids, long routeId) {
        ResponseEntity<AssignmentBulkResponse> r = restTemplate().exchange("/api/assignments/bulk", HttpMethod.POST,
                new HttpEntity<>(new AssignmentBulkRequest(ids, routeId, TODAY), auth(admin)), AssignmentBulkResponse.class);
        assertThat(r.getStatusCode()).isEqualTo(HttpStatus.OK);
        return r.getBody();
    }

    private List<StopResponse> stops(User admin, long routeId) {
        return Arrays.asList(restTemplate().exchange("/api/routes/" + routeId + "/stops", HttpMethod.GET,
                new HttpEntity<>(auth(admin)), StopResponse[].class).getBody());
    }

    private static String tag() {
        return UUID.randomUUID().toString().substring(0, 8);
    }

    // ---- oluşturma / güncelleme / temizleme ----

    @Test
    void create_withLocation_roundTripsAsDouble_withSixDecimals() {
        User admin = admin();
        ResponseEntity<StudentResponse> created = create(admin, createReq("Konumlu " + tag(), "Çamlık", "1. Sk. 2",
                new BigDecimal("38.462123"), new BigDecimal("27.215987")), StudentResponse.class);

        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(created.getBody().latitude()).isEqualTo(38.462123);
        assertThat(created.getBody().longitude()).isEqualTo(27.215987);

        Student stored = studentRepository.findById(created.getBody().id()).orElseThrow();
        assertThat(stored.getLatitude()).isEqualByComparingTo("38.462123");
        assertThat(stored.getLongitude()).isEqualByComparingTo("27.215987");

        StudentResponse fetched = get(admin, created.getBody().id());
        assertThat(fetched.latitude()).isEqualTo(38.462123);
        assertThat(fetched.longitude()).isEqualTo(27.215987);
    }

    @Test
    void create_withMoreThanSixDecimals_isStoredAndReturnedRoundedToSix() {
        User admin = admin();
        ResponseEntity<StudentResponse> created = create(admin, createReq("Hassas " + tag(), "Çamlık", "1. Sk. 3",
                new BigDecimal("38.4621234"), new BigDecimal("27.2159876")), StudentResponse.class);
        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.OK);

        StudentResponse fetched = get(admin, created.getBody().id());
        assertThat(fetched.latitude()).isEqualTo(38.462123);
        assertThat(fetched.longitude()).isEqualTo(27.215988);
    }

    @Test
    void create_withoutLocation_returnsNullCoordinates() {
        ResponseEntity<StudentResponse> created = create(admin(), createReq("Konumsuz " + tag(), "Çamlık", "1. Sk. 4",
                null, null), StudentResponse.class);
        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(created.getBody().latitude()).isNull();
        assertThat(created.getBody().longitude()).isNull();
    }

    @Test
    void create_invalidLocation_returns400() {
        User admin = admin();
        ResponseEntity<ApiError> onlyLat = create(admin, createReq("Yarım " + tag(), null, null, new BigDecimal("38.4"),
                null), ApiError.class);
        assertThat(onlyLat.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(onlyLat.getBody().message()).isEqualTo("Enlem ve boylam birlikte gönderilmelidir.");

        ResponseEntity<ApiError> onlyLng = create(admin, createReq("Yarım " + tag(), null, null, null,
                new BigDecimal("27.1")), ApiError.class);
        assertThat(onlyLng.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(onlyLng.getBody().message()).isEqualTo("Enlem ve boylam birlikte gönderilmelidir.");

        ResponseEntity<ApiError> badLat = create(admin, createReq("Aralık " + tag(), null, null, new BigDecimal("90.1"),
                new BigDecimal("27")), ApiError.class);
        assertThat(badLat.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(badLat.getBody().fieldErrors()).extracting(ApiError.FieldErrorItem::message)
                .contains("Enlem -90 ile 90 arasında olmalıdır.");

        ResponseEntity<ApiError> badLng = create(admin, createReq("Aralık " + tag(), null, null, new BigDecimal("38"),
                new BigDecimal("180.5")), ApiError.class);
        assertThat(badLng.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(badLng.getBody().fieldErrors()).extracting(ApiError.FieldErrorItem::message)
                .contains("Boylam -180 ile 180 arasında olmalıdır.");
    }

    @Test
    void patch_setsMovesAndClearsLocation_andOtherPatchesKeepIt() {
        User admin = admin();
        long id = create(admin, createReq("Güncellenecek " + tag(), "Çamlık", "2. Sk. 1", null, null),
                StudentResponse.class).getBody().id();

        ResponseEntity<StudentResponse> set = patch(admin, id, location(new BigDecimal("38.4"), new BigDecimal("27.1"),
                null), StudentResponse.class);
        assertThat(set.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(set.getBody().latitude()).isEqualTo(38.4);
        assertThat(set.getBody().longitude()).isEqualTo(27.1);

        // Konum alanı olmayan PATCH konuma dokunmaz.
        ResponseEntity<StudentResponse> renamed = patch(admin, id, new StudentUpdateRequest(null, null, null, null, "4-B"),
                StudentResponse.class);
        assertThat(renamed.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(renamed.getBody().grade()).isEqualTo("4-B");
        assertThat(renamed.getBody().latitude()).isEqualTo(38.4);
        assertThat(renamed.getBody().longitude()).isEqualTo(27.1);

        // clearLocation=false + koordinat = taşıma.
        ResponseEntity<StudentResponse> moved = patch(admin, id, location(new BigDecimal("38.470001"),
                new BigDecimal("27.220002"), false), StudentResponse.class);
        assertThat(moved.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(moved.getBody().latitude()).isEqualTo(38.470001);
        assertThat(moved.getBody().longitude()).isEqualTo(27.220002);

        ResponseEntity<StudentResponse> cleared = patch(admin, id, location(null, null, true), StudentResponse.class);
        assertThat(cleared.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(cleared.getBody().latitude()).isNull();
        assertThat(cleared.getBody().longitude()).isNull();
        Student stored = studentRepository.findById(id).orElseThrow();
        assertThat(stored.getLatitude()).isNull();
        assertThat(stored.getLongitude()).isNull();
        assertThat(get(admin, id).latitude()).isNull();
    }

    @Test
    void patch_invalidLocationCombinations_return400_andLeaveLocationUnchanged() {
        User admin = admin();
        long id = create(admin, createReq("Geçersiz " + tag(), "Çamlık", "3. Sk. 1", new BigDecimal("38.4"),
                new BigDecimal("27.1")), StudentResponse.class).getBody().id();

        ResponseEntity<ApiError> clearWithCoords = patch(admin, id, location(new BigDecimal("38.5"),
                new BigDecimal("27.2"), true), ApiError.class);
        assertThat(clearWithCoords.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(clearWithCoords.getBody().message()).isEqualTo("clearLocation ile enlem/boylam birlikte gönderilemez.");

        ResponseEntity<ApiError> clearWithLng = patch(admin, id, location(null, new BigDecimal("27.2"), true),
                ApiError.class);
        assertThat(clearWithLng.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(clearWithLng.getBody().message()).isEqualTo("clearLocation ile enlem/boylam birlikte gönderilemez.");

        ResponseEntity<ApiError> onlyLat = patch(admin, id, location(new BigDecimal("38.5"), null, null), ApiError.class);
        assertThat(onlyLat.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(onlyLat.getBody().message()).isEqualTo("Enlem ve boylam birlikte gönderilmelidir.");

        ResponseEntity<ApiError> outOfRange = patch(admin, id, location(new BigDecimal("-91"), new BigDecimal("27"),
                null), ApiError.class);
        assertThat(outOfRange.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(outOfRange.getBody().fieldErrors()).extracting(ApiError.FieldErrorItem::message)
                .contains("Enlem -90 ile 90 arasında olmalıdır.");

        Student stored = studentRepository.findById(id).orElseThrow();
        assertThat(stored.getLatitude()).isEqualByComparingTo("38.4");
        assertThat(stored.getLongitude()).isEqualByComparingTo("27.1");
    }

    @Test
    void parent_cannotPatchLocation() {
        User admin = admin();
        long id = create(admin, createReq("Veli PATCH " + tag(), "Çamlık", "4. Sk. 1", null, null),
                StudentResponse.class).getBody().id();
        User parent = TestUsers.createUser(userRepository, passwordEncoder, Role.PARENT, true);

        ResponseEntity<String> r = patch(parent, id, location(new BigDecimal("38"), new BigDecimal("27"), null),
                String.class);
        assertThat(r.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(studentRepository.findById(id).orElseThrow().getLatitude()).isNull();
    }

    // ---- ev durağı ----

    @Test
    void homeStop_createdForLocatedStudent_getsStudentCoordinates() {
        User admin = admin();
        String nb = "Konumlu Mah. " + tag();
        long id = create(admin, createReq("Ev Konumlu " + tag(), nb, "5. Sk. 1", new BigDecimal("38.451234"),
                new BigDecimal("27.201234")), StudentResponse.class).getBody().id();
        long unlocatedId = create(admin, createReq("Ev Konumsuz " + tag(), nb, "6. Sk. 1", null, null),
                StudentResponse.class).getBody().id();
        long routeId = route(admin, RouteDirection.MORNING);

        assertThat(bulk(admin, List.of(id, unlocatedId), routeId).doneStudentIds()).containsExactly(id, unlocatedId);

        List<StopResponse> list = stops(admin, routeId);
        assertThat(list).hasSize(2);
        StopResponse located = list.stream().filter(s -> s.students().stream().anyMatch(x -> x.studentId() == id))
                .findFirst().orElseThrow();
        assertThat(located.kind()).isEqualTo(StopKind.HOME);
        assertThat(located.latitude()).isEqualTo(38.451234);
        assertThat(located.longitude()).isEqualTo(27.201234);
        StopResponse plain = list.stream().filter(s -> !s.id().equals(located.id())).findFirst().orElseThrow();
        assertThat(plain.latitude()).isNull();
        assertThat(plain.longitude()).isNull();
    }

    @Test
    void locationSetLater_copiedOnlyToHomeStopsWithoutCoordinates_acrossRoutes() {
        User admin = admin();
        String nb = "Sonradan Mah. " + tag();
        long id = create(admin, createReq("Sonradan " + tag(), nb, "7. Sk. 1", null, null), StudentResponse.class)
                .getBody().id();
        long morning = route(admin, RouteDirection.MORNING);
        long afternoon = route(admin, RouteDirection.AFTERNOON);
        bulk(admin, List.of(id), morning);
        bulk(admin, List.of(id), afternoon);

        StopResponse mStop = stops(admin, morning).get(0);
        StopResponse aStop = stops(admin, afternoon).get(0);
        assertThat(mStop.latitude()).isNull();
        assertThat(aStop.latitude()).isNull();

        // Akşam durağı elle konumlanmış olsun: dokunulmamalı.
        Stop manual = stopRepository.findById(aStop.id()).orElseThrow();
        manual.setLatitude(new BigDecimal("38.300000"));
        manual.setLongitude(new BigDecimal("27.300000"));
        stopRepository.saveAndFlush(manual);

        ResponseEntity<StudentResponse> set = patch(admin, id, location(new BigDecimal("38.411111"),
                new BigDecimal("27.122222"), null), StudentResponse.class);
        assertThat(set.getStatusCode()).isEqualTo(HttpStatus.OK);

        StopResponse mAfter = stops(admin, morning).get(0);
        assertThat(mAfter.id()).isEqualTo(mStop.id());
        assertThat(mAfter.latitude()).isEqualTo(38.411111);
        assertThat(mAfter.longitude()).isEqualTo(27.122222);
        StopResponse aAfter = stops(admin, afternoon).get(0);
        assertThat(aAfter.latitude()).isEqualTo(38.3);
        assertThat(aAfter.longitude()).isEqualTo(27.3);

        // Konum taşınınca artık konumlu durak değişmez (yalnız konumsuzlara kopyalanır).
        patch(admin, id, location(new BigDecimal("38.499999"), new BigDecimal("27.199999"), null), StudentResponse.class);
        assertThat(stops(admin, morning).get(0).latitude()).isEqualTo(38.411111);

        // Konumu temizlemek durağın konumunu silmez.
        patch(admin, id, location(null, null, true), StudentResponse.class);
        assertThat(stops(admin, morning).get(0).latitude()).isEqualTo(38.411111);
    }

    @Test
    void siblingCreatedWithLocation_copiesToExistingSharedHomeStop() {
        User admin = admin();
        String nb = "Kardeş Mah. " + tag();
        long elder = create(admin, createReq("Abla " + tag(), nb, "8. Sk. 5", null, null), StudentResponse.class)
                .getBody().id();
        long routeId = route(admin, RouteDirection.MORNING);
        bulk(admin, List.of(elder), routeId);
        assertThat(stops(admin, routeId).get(0).latitude()).isNull();

        // Aynı adres (büyük/küçük harf ve boşluk farkıyla) + konum: paylaşılan ev durağı konumu alır.
        ResponseEntity<StudentResponse> younger = create(admin, new StudentCreateRequest("Kardeş " + tag(),
                LocalDate.of(2017, 1, 1), null, null, null, "izmir", "BORNOVA", "  " + nb.toLowerCase(), " 8. Sk.  5 ",
                new BigDecimal("38.420000"), new BigDecimal("27.130000")), StudentResponse.class);
        assertThat(younger.getStatusCode()).isEqualTo(HttpStatus.OK);

        StopResponse stop = stops(admin, routeId).get(0);
        assertThat(stop.latitude()).isEqualTo(38.42);
        assertThat(stop.longitude()).isEqualTo(27.13);
    }

    // ---- pano ----

    @Test
    void board_reportsHasLocation() {
        User admin = admin();
        long located = create(admin, createReq("Pano Konumlu " + tag(), "Pano Mah.", "9. Sk. 1",
                new BigDecimal("38.4"), new BigDecimal("27.1")), StudentResponse.class).getBody().id();
        long unlocated = create(admin, createReq("Pano Konumsuz " + tag(), "Pano Mah.", "9. Sk. 2", null, null),
                StudentResponse.class).getBody().id();

        List<AssignmentBoardRow> rows = Arrays.asList(restTemplate().exchange(
                "/api/assignments/board?direction=MORNING&date=" + TODAY, HttpMethod.GET, new HttpEntity<>(auth(admin)),
                AssignmentBoardRow[].class).getBody());
        AssignmentBoardRow a = rows.stream().filter(r -> r.studentId().equals(located)).findFirst().orElseThrow();
        AssignmentBoardRow b = rows.stream().filter(r -> r.studentId().equals(unlocated)).findFirst().orElseThrow();
        assertThat(a.hasLocation()).isTrue();
        assertThat(a.hasAddress()).isTrue();
        assertThat(b.hasLocation()).isFalse();
        assertThat(b.hasAddress()).isTrue();
    }
}
