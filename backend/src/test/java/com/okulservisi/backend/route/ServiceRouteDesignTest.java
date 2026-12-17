package com.okulservisi.backend.route;

import static org.assertj.core.api.Assertions.assertThat;

import com.okulservisi.backend.auth.security.JwtService;
import com.okulservisi.backend.common.web.ApiError;
import com.okulservisi.backend.driver.entity.Driver;
import com.okulservisi.backend.driver.repository.DriverRepository;
import com.okulservisi.backend.route.dto.request.AssignmentCreateRequest;
import com.okulservisi.backend.route.dto.request.RouteCreateRequest;
import com.okulservisi.backend.route.dto.request.RouteUpdateRequest;
import com.okulservisi.backend.route.dto.request.StopCreateRequest;
import com.okulservisi.backend.route.dto.request.StopMergeRequest;
import com.okulservisi.backend.route.dto.request.StopUpdateRequest;
import com.okulservisi.backend.route.dto.response.AssignmentResponse;
import com.okulservisi.backend.route.dto.response.RouteResponse;
import com.okulservisi.backend.route.dto.response.StopResponse;
import com.okulservisi.backend.route.entity.RouteDirection;
import com.okulservisi.backend.route.entity.StopKind;
import com.okulservisi.backend.route.repository.StopRepository;
import com.okulservisi.backend.student.entity.Student;
import com.okulservisi.backend.student.repository.StudentRepository;
import com.okulservisi.backend.support.AbstractIntegrationTest;
import com.okulservisi.backend.support.TestUsers;
import com.okulservisi.backend.trip.dto.request.TripCreateRequest;
import com.okulservisi.backend.trip.dto.request.TripUpdateRequest;
import com.okulservisi.backend.trip.dto.response.TripResponse;
import com.okulservisi.backend.user.entity.Role;
import com.okulservisi.backend.user.entity.User;
import com.okulservisi.backend.user.repository.UserRepository;
import com.okulservisi.backend.vehicle.entity.Vehicle;
import com.okulservisi.backend.vehicle.repository.VehicleRepository;
import java.math.BigDecimal;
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

/**
 * V22 (2026-12-16) servis operasyonu: güzergâh hedef saati, durak konumu + tarif notu, "Tek durakta birleştir" ve
 * seferlerde aynı yön yerine saat aralığı çakışması.
 */
class ServiceRouteDesignTest extends AbstractIntegrationTest {

    @Autowired private UserRepository userRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JwtService jwtService;
    @Autowired private StudentRepository studentRepository;
    @Autowired private StopRepository stopRepository;
    @Autowired private VehicleRepository vehicleRepository;
    @Autowired private DriverRepository driverRepository;

    private static final LocalDate TODAY = LocalDate.now(ZoneId.of("Europe/Istanbul"));

    private HttpHeaders auth(User user) {
        HttpHeaders headers = new HttpHeaders();
        headers.set("Authorization", "Bearer " + jwtService.generateAccessToken(user.getId(), user.getEmail(), user.getRole()));
        return headers;
    }

    private User admin() {
        return TestUsers.createUser(userRepository, passwordEncoder, Role.ADMIN, true);
    }

    private RouteResponse route(User admin, RouteDirection direction, LocalTime target) {
        ResponseEntity<RouteResponse> r = restTemplate().exchange("/api/routes", HttpMethod.POST,
                new HttpEntity<>(new RouteCreateRequest("Saatli " + UUID.randomUUID(), direction, target), auth(admin)),
                RouteResponse.class);
        assertThat(r.getStatusCode()).isEqualTo(HttpStatus.OK);
        return r.getBody();
    }

    private StopResponse stop(User admin, long routeId, int seq, LocalTime time) {
        ResponseEntity<StopResponse> r = restTemplate().exchange("/api/routes/" + routeId + "/stops", HttpMethod.POST,
                new HttpEntity<>(new StopCreateRequest("Durak " + seq, seq, time, null, null, null), auth(admin)),
                StopResponse.class);
        assertThat(r.getStatusCode()).isEqualTo(HttpStatus.OK);
        return r.getBody();
    }

    private List<StopResponse> stops(User admin, long routeId) {
        return Arrays.asList(restTemplate().exchange("/api/routes/" + routeId + "/stops", HttpMethod.GET,
                new HttpEntity<>(auth(admin)), StopResponse[].class).getBody());
    }

    private Student student(String name, String line) {
        Student s = new Student();
        s.setFullName(name);
        s.setBirthDate(LocalDate.of(2015, 6, 1));
        s.setActive(true);
        s.setCity("İzmir");
        s.setDistrict("Bornova");
        s.setNeighborhood("Kazımdirik Mah.");
        s.setAddressLine(line);
        return studentRepository.save(s);
    }

    private Vehicle vehicle() {
        Vehicle v = new Vehicle();
        v.setPlate("V22-" + UUID.randomUUID().toString().substring(0, 8));
        v.setCapacity(16);
        v.setActive(true);
        return vehicleRepository.save(v);
    }

    private Driver driver() {
        Driver d = new Driver();
        d.setUser(TestUsers.createUser(userRepository, passwordEncoder, Role.DRIVER, true));
        d.setLicenseNo("LIC-" + UUID.randomUUID());
        d.setActive(true);
        return driverRepository.save(d);
    }

    private <T> ResponseEntity<T> createTrip(User admin, long routeId, Vehicle v, Driver d, LocalDate date,
            RouteDirection direction, LocalTime start, Class<T> type) {
        return restTemplate().exchange("/api/trips", HttpMethod.POST, new HttpEntity<>(
                new TripCreateRequest(routeId, v.getId(), d.getId(), null, date, direction, start), auth(admin)), type);
    }

    @Test
    void route_targetTime_isStoredAndPatchable() {
        User admin = admin();
        RouteResponse r = route(admin, RouteDirection.MORNING, LocalTime.of(8, 15));
        assertThat(r.targetTime()).isEqualTo(LocalTime.of(8, 15));

        ResponseEntity<RouteResponse> patched = restTemplate().exchange("/api/routes/" + r.id(), HttpMethod.PATCH,
                new HttpEntity<>(new RouteUpdateRequest(null, null, null, LocalTime.of(8, 40)), auth(admin)),
                RouteResponse.class);
        assertThat(patched.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(patched.getBody().targetTime()).isEqualTo(LocalTime.of(8, 40));
        assertThat(patched.getBody().direction()).isEqualTo(RouteDirection.MORNING);
    }

    @Test
    void stop_locationAndNote_createPatchClear_andPairValidation() {
        User admin = admin();
        long routeId = route(admin, RouteDirection.MORNING, null).id();
        ResponseEntity<StopResponse> created = restTemplate().exchange("/api/routes/" + routeId + "/stops",
                HttpMethod.POST, new HttpEntity<>(new StopCreateRequest("Gül Sitesi", 1, LocalTime.of(7, 10),
                        new BigDecimal("38.462100"), new BigDecimal("27.215300"), "Çıtır Ekmek Fırını yanı"), auth(admin)),
                StopResponse.class);
        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.OK);
        StopResponse s = created.getBody();
        assertThat(s.latitude()).isEqualTo(38.4621);
        assertThat(s.longitude()).isEqualTo(27.2153);
        assertThat(s.note()).isEqualTo("Çıtır Ekmek Fırını yanı");

        String url = "/api/routes/" + routeId + "/stops/" + s.id();
        ResponseEntity<ApiError> onlyLat = restTemplate().exchange(url, HttpMethod.PATCH, new HttpEntity<>(
                new StopUpdateRequest(null, null, null, new BigDecimal("38.5"), null, null, null), auth(admin)),
                ApiError.class);
        assertThat(onlyLat.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

        ResponseEntity<ApiError> outOfRange = restTemplate().exchange(url, HttpMethod.PATCH, new HttpEntity<>(
                new StopUpdateRequest(null, null, null, new BigDecimal("91"), new BigDecimal("27"), null, null),
                auth(admin)), ApiError.class);
        assertThat(outOfRange.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

        ResponseEntity<StopResponse> moved = restTemplate().exchange(url, HttpMethod.PATCH, new HttpEntity<>(
                new StopUpdateRequest(null, null, null, new BigDecimal("38.47"), new BigDecimal("27.22"), "", null),
                auth(admin)), StopResponse.class);
        assertThat(moved.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(moved.getBody().latitude()).isEqualTo(38.47);
        assertThat(moved.getBody().note()).isNull();

        ResponseEntity<StopResponse> cleared = restTemplate().exchange(url, HttpMethod.PATCH, new HttpEntity<>(
                new StopUpdateRequest(null, null, null, null, null, null, true), auth(admin)), StopResponse.class);
        assertThat(cleared.getBody().latitude()).isNull();
        assertThat(cleared.getBody().longitude()).isNull();
    }

    @Test
    void merge_movesStudentsToSharedStop_deletesEmptiedStops_andDriverCannotMerge() {
        User admin = admin();
        long routeId = route(admin, RouteDirection.MORNING, LocalTime.of(8, 30)).id();
        Student a = student("Ayşe Site", "Gül Sitesi A Blok");
        Student b = student("Berk Site", "Gül Sitesi B Blok");
        Student c = student("Cem Site", "Gül Sitesi C Blok");
        for (Student s : List.of(a, b, c)) {
            ResponseEntity<AssignmentResponse> res = restTemplate().exchange("/api/assignments", HttpMethod.POST,
                    new HttpEntity<>(new AssignmentCreateRequest(s.getId(), routeId, null, RouteDirection.MORNING, TODAY,
                            null), auth(admin)), AssignmentResponse.class);
            assertThat(res.getStatusCode()).isEqualTo(HttpStatus.OK);
        }
        List<StopResponse> before = stops(admin, routeId);
        assertThat(before).hasSize(3);
        long second = before.get(1).id();
        long third = before.get(2).id();
        long first = before.get(0).id();

        User driverUser = TestUsers.createUser(userRepository, passwordEncoder, Role.DRIVER, true);
        ResponseEntity<ApiError> forbidden = restTemplate().exchange("/api/routes/" + routeId + "/stops/merge",
                HttpMethod.POST, new HttpEntity<>(new StopMergeRequest(List.of(second, third), "X", null, null, null),
                        auth(driverUser)), ApiError.class);
        assertThat(forbidden.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);

        ResponseEntity<StopResponse> merged = restTemplate().exchange("/api/routes/" + routeId + "/stops/merge",
                HttpMethod.POST, new HttpEntity<>(new StopMergeRequest(List.of(second, first, third), "Gül Sitesi önü",
                        "Çıtır Ekmek Fırını yanı", new BigDecimal("38.4621"), new BigDecimal("27.2153")), auth(admin)),
                StopResponse.class);
        assertThat(merged.getStatusCode()).isEqualTo(HttpStatus.OK);
        StopResponse shared = merged.getBody();
        assertThat(shared.id()).isEqualTo(second);
        assertThat(shared.kind()).isEqualTo(StopKind.MANUAL);
        assertThat(shared.name()).isEqualTo("Gül Sitesi önü");
        assertThat(shared.note()).isEqualTo("Çıtır Ekmek Fırını yanı");
        assertThat(shared.latitude()).isEqualTo(38.4621);
        assertThat(shared.students()).extracting(StopResponse.StopStudentResponse::fullName)
                .containsExactlyInAnyOrder("Ayşe Site", "Berk Site", "Cem Site");

        List<StopResponse> after = stops(admin, routeId);
        assertThat(after).extracting(StopResponse::id).containsExactly(second);
        assertThat(stopRepository.findById(first)).isEmpty();
        assertThat(stopRepository.findById(third)).isEmpty();

        ResponseEntity<ApiError> single = restTemplate().exchange("/api/routes/" + routeId + "/stops/merge",
                HttpMethod.POST, new HttpEntity<>(new StopMergeRequest(List.of(second, second), "Tek", null, null, null),
                        auth(admin)), ApiError.class);
        assertThat(single.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void mergeAndDelete_keepSequenceContiguous_reorderKeepsTimeSlotsAscending() {
        User admin = admin();
        long routeId = route(admin, RouteDirection.MORNING, LocalTime.of(8, 30)).id();
        List<StopResponse> created = new java.util.ArrayList<>();
        for (int i = 1; i <= 5; i++) {
            created.add(stop(admin, routeId, i, LocalTime.of(7, 0).plusMinutes(5L * (i - 1))));
        }

        ResponseEntity<StopResponse> merged = restTemplate().exchange("/api/routes/" + routeId + "/stops/merge",
                HttpMethod.POST, new HttpEntity<>(new StopMergeRequest(List.of(created.get(1).id(), created.get(2).id()),
                        "Ortak", null, null, null), auth(admin)), StopResponse.class);
        assertThat(merged.getStatusCode()).isEqualTo(HttpStatus.OK);
        List<StopResponse> afterMerge = stops(admin, routeId);
        assertThat(afterMerge).extracting(StopResponse::sequenceNo).containsExactly(1, 2, 3, 4);
        assertThat(afterMerge).extracting(StopResponse::id).containsExactly(created.get(0).id(), created.get(1).id(),
                created.get(3).id(), created.get(4).id());

        List<Long> reversed = new java.util.ArrayList<>(afterMerge.stream().map(StopResponse::id).toList());
        java.util.Collections.reverse(reversed);
        ResponseEntity<StopResponse[]> reordered = restTemplate().exchange("/api/routes/" + routeId + "/stops/order",
                HttpMethod.PUT, new HttpEntity<>(java.util.Map.of("stopIds", reversed), auth(admin)), StopResponse[].class);
        assertThat(reordered.getStatusCode()).isEqualTo(HttpStatus.OK);
        List<StopResponse> afterOrder = stops(admin, routeId);
        assertThat(afterOrder).extracting(StopResponse::id).containsExactlyElementsOf(reversed);
        assertThat(afterOrder).extracting(StopResponse::plannedTime).containsExactly(LocalTime.of(7, 0),
                LocalTime.of(7, 5), LocalTime.of(7, 15), LocalTime.of(7, 20));

        ResponseEntity<Void> deleted = restTemplate().exchange("/api/routes/" + routeId + "/stops/" + reversed.get(1),
                HttpMethod.DELETE, new HttpEntity<>(auth(admin)), Void.class);
        assertThat(deleted.getStatusCode().is2xxSuccessful()).isTrue();
        assertThat(stops(admin, routeId)).extracting(StopResponse::sequenceNo).containsExactly(1, 2, 3);
    }

    @Test
    void trips_sameVehicleSameDirection_allowedWhenTimesDoNotOverlap_rejectedWhenTheyDo() {
        User admin = admin();
        LocalDate date = LocalDate.of(2027, 2, 3);
        Vehicle v = vehicle();
        Driver d = driver();
        // İkili öğretim: sabah 07:00–07:50 toplama, öğlen 12:00–12:40 toplama — aynı yön, ayrı saat.
        long early = route(admin, RouteDirection.MORNING, LocalTime.of(7, 50)).id();
        stop(admin, early, 1, LocalTime.of(7, 0));
        stop(admin, early, 2, LocalTime.of(7, 20));
        long noon = route(admin, RouteDirection.MORNING, LocalTime.of(12, 40)).id();
        stop(admin, noon, 1, LocalTime.of(12, 0));
        long overlapping = route(admin, RouteDirection.MORNING, LocalTime.of(7, 45)).id();
        stop(admin, overlapping, 1, LocalTime.of(7, 30));

        assertThat(createTrip(admin, early, v, d, date, RouteDirection.MORNING, null, TripResponse.class)
                .getStatusCode()).isEqualTo(HttpStatus.OK);
        ResponseEntity<TripResponse> second = createTrip(admin, noon, v, d, date, RouteDirection.MORNING, null,
                TripResponse.class);
        assertThat(second.getStatusCode()).isEqualTo(HttpStatus.OK);

        ResponseEntity<ApiError> clash = createTrip(admin, overlapping, v, driver(), date, RouteDirection.MORNING, null,
                ApiError.class);
        assertThat(clash.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(clash.getBody().message()).contains("Bu araç", "07:00");

        ResponseEntity<ApiError> driverClash = createTrip(admin, overlapping, vehicle(), d, date,
                RouteDirection.MORNING, null, ApiError.class);
        assertThat(driverClash.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(driverClash.getBody().message()).contains("Bu şoför");

        // Öğlen seferini sabaha çekmek (planlanan çıkış 07:10) aralığı sabah seferiyle örtüştürür → 409.
        ResponseEntity<ApiError> moved = restTemplate().exchange("/api/trips/" + second.getBody().id(),
                HttpMethod.PATCH, new HttpEntity<>(new TripUpdateRequest(LocalTime.of(7, 10), null, null, null, null),
                        auth(admin)), ApiError.class);
        assertThat(moved.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    }
}
