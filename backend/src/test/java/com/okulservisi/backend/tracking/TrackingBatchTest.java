package com.okulservisi.backend.tracking;

import static org.assertj.core.api.Assertions.assertThat;

import com.okulservisi.backend.auth.security.JwtService;
import com.okulservisi.backend.common.web.ApiError;
import com.okulservisi.backend.driver.entity.Driver;
import com.okulservisi.backend.driver.repository.DriverRepository;
import com.okulservisi.backend.hostess.entity.Hostess;
import com.okulservisi.backend.hostess.repository.HostessRepository;
import com.okulservisi.backend.route.entity.Route;
import com.okulservisi.backend.route.entity.RouteDirection;
import com.okulservisi.backend.route.repository.RouteRepository;
import com.okulservisi.backend.support.AbstractIntegrationTest;
import com.okulservisi.backend.support.TestUsers;
import com.okulservisi.backend.tracking.dto.response.LocationAckResponse;
import com.okulservisi.backend.tracking.dto.response.LocationBatchResponse;
import com.okulservisi.backend.tracking.dto.response.LocationResponse;
import com.okulservisi.backend.tracking.entity.VehicleLocation;
import com.okulservisi.backend.tracking.repository.VehicleLocationRepository;
import com.okulservisi.backend.trip.entity.Trip;
import com.okulservisi.backend.trip.entity.TripStatus;
import com.okulservisi.backend.trip.repository.TripRepository;
import com.okulservisi.backend.user.entity.Role;
import com.okulservisi.backend.user.entity.User;
import com.okulservisi.backend.user.repository.UserRepository;
import com.okulservisi.backend.vehicle.entity.Vehicle;
import com.okulservisi.backend.vehicle.repository.VehicleRepository;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * docs/API.md "16. Konum takibi" — Sprint 5 (2026-12-18): {@code POST .../locations/batch}, gelecekteki
 * {@code recordedAt} reddi (her iki uç), tekil uç idempotency'si ve sırasız toplu gönderim sonrası
 * {@code GET /latest}. Uygulama saati {@code Clock.systemUTC()} (test profilinde de), bu yüzden zamanlar
 * {@code Instant.now()} etrafında, sınırlardan bol paylı seçilir.
 */
class TrackingBatchTest extends AbstractIntegrationTest {

    @Autowired private UserRepository userRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JwtService jwtService;
    @Autowired private DriverRepository driverRepository;
    @Autowired private HostessRepository hostessRepository;
    @Autowired private VehicleRepository vehicleRepository;
    @Autowired private RouteRepository routeRepository;
    @Autowired private TripRepository tripRepository;
    @Autowired private VehicleLocationRepository vehicleLocationRepository;
    @Autowired private JdbcTemplate jdbcTemplate;

    // ---------- fixture yardımcıları (TrackingControllerTest ile aynı desen) ----------

    private HttpHeaders authHeaderFor(User user) {
        String token = jwtService.generateAccessToken(user.getId(), user.getEmail(), user.getRole());
        HttpHeaders headers = new HttpHeaders();
        headers.set("Authorization", "Bearer " + token);
        return headers;
    }

    private Driver createDriver() {
        User user = TestUsers.createUser(userRepository, passwordEncoder, Role.DRIVER, true);
        Driver driver = new Driver();
        driver.setUser(user);
        driver.setLicenseNo("LIC-" + UUID.randomUUID());
        driver.setActive(true);
        return driverRepository.save(driver);
    }

    private Hostess createHostess() {
        User user = TestUsers.createUser(userRepository, passwordEncoder, Role.HOSTESS, true);
        Hostess hostess = new Hostess();
        hostess.setUser(user);
        hostess.setActive(true);
        return hostessRepository.save(hostess);
    }

    private Trip createTrip(Driver driver, Hostess hostess, LocalDate businessDate, TripStatus status,
            Instant startedAt) {
        Vehicle vehicle = new Vehicle();
        vehicle.setPlate("TRB-" + UUID.randomUUID().toString().substring(0, 8));
        vehicle.setCapacity(20);
        vehicle.setActive(true);
        vehicle = vehicleRepository.save(vehicle);

        Route route = new Route();
        route.setName("Tracking Batch Route " + UUID.randomUUID());
        route.setDirection(RouteDirection.MORNING);
        route.setActive(true);
        route = routeRepository.save(route);

        Trip trip = new Trip();
        trip.setRoute(route);
        trip.setVehicle(vehicle);
        trip.setDriver(driver);
        trip.setHostess(hostess);
        trip.setBusinessDate(businessDate);
        trip.setDirection(RouteDirection.MORNING);
        trip.setStatus(status);
        trip.setStartedAt(startedAt);
        return tripRepository.save(trip);
    }

    private Trip createInProgressTrip(Driver driver, LocalDate businessDate) {
        return createTrip(driver, null, businessDate, TripStatus.IN_PROGRESS, Instant.now());
    }

    private VehicleLocation insertLocation(Trip trip, Instant recordedAt) {
        VehicleLocation location = new VehicleLocation();
        location.setTrip(trip);
        location.setLat(new BigDecimal("40.123456"));
        location.setLng(new BigDecimal("29.654321"));
        location.setRecordedAt(recordedAt);
        return vehicleLocationRepository.save(location);
    }

    private static Map<String, Object> point(double lat, double lng, Instant recordedAt) {
        Map<String, Object> p = new HashMap<>();
        p.put("lat", lat);
        p.put("lng", lng);
        p.put("recordedAt", recordedAt.toString());
        return p;
    }

    private static Map<String, Object> batchBody(List<?> points) {
        Map<String, Object> body = new HashMap<>();
        body.put("points", points);
        return body;
    }

    private <T> ResponseEntity<T> postBatch(Trip trip, User user, List<?> points, Class<T> type) {
        return restTemplate().exchange(
                "/api/tracking/trips/" + trip.getId() + "/locations/batch", HttpMethod.POST,
                new HttpEntity<>(batchBody(points), authHeaderFor(user)), type);
    }

    private <T> ResponseEntity<T> postSingle(Trip trip, User user, Map<String, Object> body, Class<T> type) {
        return restTemplate().exchange(
                "/api/tracking/trips/" + trip.getId() + "/locations", HttpMethod.POST,
                new HttpEntity<>(body, authHeaderFor(user)), type);
    }

    private int countLocations(Trip trip) {
        Integer count = jdbcTemplate.queryForObject(
                "select count(*) from vehicle_location where trip_id = ?", Integer.class, trip.getId());
        return count == null ? 0 : count;
    }

    // ---------- toplu uç: kabul/atlama sayıları ----------

    @Test
    void batch_countsAcceptedAndSkipped_withInBatchAndAlreadyStoredDuplicates() {
        Driver driver = createDriver();
        Trip trip = createInProgressTrip(driver, LocalDate.of(2026, 8, 1));
        Instant base = Instant.now().minusSeconds(60).truncatedTo(ChronoUnit.MICROS);
        Instant t1 = base;
        Instant t2 = base.plusSeconds(5);
        Instant t3 = base.plusSeconds(10);
        Instant stored = base.plusSeconds(15);
        insertLocation(trip, stored);

        List<Map<String, Object>> points = List.of(
                point(40.10, 29.10, t1),
                point(40.20, 29.20, t2),
                point(40.99, 29.99, t1), // batch içi yinelenen (ilki kazanır)
                point(40.30, 29.30, t3),
                point(40.40, 29.40, stored)); // zaten kayıtlı

        ResponseEntity<LocationBatchResponse> response =
                postBatch(trip, driver.getUser(), points, LocationBatchResponse.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody().accepted()).isEqualTo(3);
        assertThat(response.getBody().skipped()).as("skipped = gönderilen - kabul edilen").isEqualTo(2);
        assertThat(countLocations(trip)).as("1 önceden kayıtlı + 3 yeni").isEqualTo(4);

        BigDecimal latAtT1 = jdbcTemplate.queryForObject(
                "select lat from vehicle_location where trip_id = ? and recorded_at = ?",
                BigDecimal.class, trip.getId(), java.sql.Timestamp.from(t1));
        assertThat(latAtT1).as("batch içi yinelenende ilk nokta kazanır").isEqualByComparingTo("40.10");

        // Aynı batch tekrar gönderilirse (istemci yeniden denemesi) hiçbiri yazılmaz.
        ResponseEntity<LocationBatchResponse> retry =
                postBatch(trip, driver.getUser(), points, LocationBatchResponse.class);
        assertThat(retry.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(retry.getBody().accepted()).isZero();
        assertThat(retry.getBody().skipped()).isEqualTo(5);
        assertThat(countLocations(trip)).isEqualTo(4);
    }

    @Test
    void batch_nanosecondPrecisionDuplicates_collapseAfterMicrosTruncation() {
        Driver driver = createDriver();
        Trip trip = createInProgressTrip(driver, LocalDate.of(2026, 8, 2));
        Instant micros = Instant.now().minusSeconds(30).truncatedTo(ChronoUnit.MICROS);
        Instant withNanos = micros.plusNanos(700); // mikro saniyeye kesilince 'micros' ile aynı

        ResponseEntity<LocationBatchResponse> response = postBatch(trip, driver.getUser(),
                List.of(point(40.1, 29.1, micros), point(40.2, 29.2, withNanos)), LocationBatchResponse.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody().accepted()).isEqualTo(1);
        assertThat(response.getBody().skipped()).isEqualTo(1);
        assertThat(countLocations(trip)).isEqualTo(1);
    }

    @Test
    void batch_skipsPointsOlderThanTripStartMinus10Minutes() {
        Driver driver = createDriver();
        Instant startedAt = Instant.now().minus(Duration.ofHours(1));
        Trip trip = createTrip(driver, null, LocalDate.of(2026, 8, 3), TripStatus.IN_PROGRESS, startedAt);

        List<Map<String, Object>> points = List.of(
                point(40.1, 29.1, startedAt.minus(Duration.ofMinutes(20))), // sınırın dışında: atlanır
                point(40.2, 29.2, startedAt.minus(Duration.ofMinutes(11))), // sınırın dışında: atlanır
                point(40.3, 29.3, startedAt.minus(Duration.ofMinutes(9))),  // sınır içinde: kabul
                point(40.4, 29.4, startedAt.plus(Duration.ofMinutes(5))));  // kabul

        ResponseEntity<LocationBatchResponse> response =
                postBatch(trip, driver.getUser(), points, LocationBatchResponse.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody().accepted()).isEqualTo(2);
        assertThat(response.getBody().skipped()).isEqualTo(2);
        assertThat(countLocations(trip)).isEqualTo(2);
    }

    // ---------- toplu uç: doğrulama (400) ----------

    @Test
    void batch_withZeroPoints_returns400() {
        Driver driver = createDriver();
        Trip trip = createInProgressTrip(driver, LocalDate.of(2026, 8, 4));

        ResponseEntity<ApiError> response = postBatch(trip, driver.getUser(), List.of(), ApiError.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(countLocations(trip)).isZero();
    }

    @Test
    void batch_with101Points_returns400_and100Points_isAccepted() {
        Driver driver = createDriver();
        Trip trip = createInProgressTrip(driver, LocalDate.of(2026, 8, 5));
        Instant base = Instant.now().minusSeconds(300).truncatedTo(ChronoUnit.MILLIS);
        List<Map<String, Object>> points = new ArrayList<>();
        for (int i = 0; i < 101; i++) {
            points.add(point(40.0 + i * 0.0001, 29.0, base.plusMillis(i * 1000L)));
        }

        ResponseEntity<ApiError> tooMany = postBatch(trip, driver.getUser(), points, ApiError.class);
        assertThat(tooMany.getStatusCode()).as("101 nokta - 400").isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(countLocations(trip)).isZero();

        ResponseEntity<LocationBatchResponse> max = postBatch(trip, driver.getUser(), points.subList(0, 100),
                LocationBatchResponse.class);
        assertThat(max.getStatusCode()).as("100 nokta - üst sınır dahil").isEqualTo(HttpStatus.OK);
        assertThat(max.getBody().accepted()).isEqualTo(100);
        assertThat(countLocations(trip)).isEqualTo(100);
    }

    @Test
    void batch_withNullItem_returns400() {
        Driver driver = createDriver();
        Trip trip = createInProgressTrip(driver, LocalDate.of(2026, 8, 6));

        ResponseEntity<ApiError> response = postBatch(trip, driver.getUser(),
                Arrays.asList(point(40.1, 29.1, Instant.now()), null), ApiError.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(countLocations(trip)).isZero();
    }

    @Test
    void batch_withInvalidLat_returns400() {
        Driver driver = createDriver();
        Trip trip = createInProgressTrip(driver, LocalDate.of(2026, 8, 7));

        ResponseEntity<ApiError> response = postBatch(trip, driver.getUser(),
                List.of(point(40.1, 29.1, Instant.now()), point(91.0, 29.1, Instant.now().minusSeconds(1))),
                ApiError.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(countLocations(trip)).isZero();
    }

    // ---------- gelecekteki recordedAt ----------

    @Test
    void batch_withSingleFuturePoint_rejectsWholeBatch_andWritesNothing() {
        Driver driver = createDriver();
        Trip trip = createInProgressTrip(driver, LocalDate.of(2026, 8, 8));
        Instant now = Instant.now();

        ResponseEntity<ApiError> response = postBatch(trip, driver.getUser(), List.of(
                point(40.1, 29.1, now.minusSeconds(20)),
                point(40.2, 29.2, now.minusSeconds(10)),
                point(40.3, 29.3, now.plus(Duration.ofMinutes(10)))), ApiError.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().message()).isEqualTo("recordedAt gelecekte olamaz.");
        assertThat(countLocations(trip)).as("tek bir gelecekteki nokta tüm isteği reddeder").isZero();
    }

    @Test
    void batch_withPointWithinClockSkew_isAccepted() {
        Driver driver = createDriver();
        Trip trip = createInProgressTrip(driver, LocalDate.of(2026, 8, 9));

        ResponseEntity<LocationBatchResponse> response = postBatch(trip, driver.getUser(),
                List.of(point(40.1, 29.1, Instant.now().plusSeconds(30))), LocationBatchResponse.class);

        assertThat(response.getStatusCode()).as("+30 sn, 2 dk payının içinde").isEqualTo(HttpStatus.OK);
        assertThat(response.getBody().accepted()).isEqualTo(1);
    }

    @Test
    void single_withFutureRecordedAt_returns400_andWritesNothing() {
        Driver driver = createDriver();
        Trip trip = createInProgressTrip(driver, LocalDate.of(2026, 8, 10));

        ResponseEntity<ApiError> response = postSingle(trip, driver.getUser(),
                point(40.1, 29.1, Instant.now().plus(Duration.ofMinutes(10))), ApiError.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().message()).isEqualTo("recordedAt gelecekte olamaz.");
        assertThat(countLocations(trip)).isZero();
    }

    // ---------- tekil uç idempotency ----------

    @Test
    void single_sameRecordedAtTwice_returnsSameId_andDoesNotAddRow() {
        Driver driver = createDriver();
        Trip trip = createInProgressTrip(driver, LocalDate.of(2026, 8, 11));
        Instant recordedAt = Instant.now().minusSeconds(5);

        ResponseEntity<LocationAckResponse> first = postSingle(trip, driver.getUser(),
                point(40.1, 29.1, recordedAt), LocationAckResponse.class);
        ResponseEntity<LocationAckResponse> second = postSingle(trip, driver.getUser(),
                point(40.9, 29.9, recordedAt), LocationAckResponse.class);

        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(second.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(second.getBody().id()).as("aynı sefer + aynı recordedAt - mevcut kaydın id'si")
                .isEqualTo(first.getBody().id());
        assertThat(second.getBody().lat()).as("mevcut kayıt döner, yeni değerler yazılmaz").isEqualTo(40.1);
        assertThat(countLocations(trip)).isEqualTo(1);
    }

    // ---------- toplu uç: yetki/durum ----------

    @Test
    void batch_asHostess_returns403() {
        Driver driver = createDriver();
        Hostess hostess = createHostess();
        Trip trip = createTrip(driver, hostess, LocalDate.of(2026, 8, 12), TripStatus.IN_PROGRESS, Instant.now());

        ResponseEntity<ApiError> response = postBatch(trip, hostess.getUser(),
                List.of(point(40.1, 29.1, Instant.now())), ApiError.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(countLocations(trip)).isZero();
    }

    @Test
    void batch_asUnassignedDriver_returns404() {
        Driver owner = createDriver();
        Driver other = createDriver();
        Trip trip = createInProgressTrip(owner, LocalDate.of(2026, 8, 13));

        ResponseEntity<ApiError> response = postBatch(trip, other.getUser(),
                List.of(point(40.1, 29.1, Instant.now())), ApiError.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(countLocations(trip)).isZero();
    }

    @Test
    void batch_whenTripNotInProgress_returns409() {
        Driver driver = createDriver();
        Trip trip = createTrip(driver, null, LocalDate.of(2026, 8, 14), TripStatus.PLANNED, null);

        ResponseEntity<ApiError> response = postBatch(trip, driver.getUser(),
                List.of(point(40.1, 29.1, Instant.now())), ApiError.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(countLocations(trip)).isZero();
    }

    // ---------- sırasız batch sonrası latest ----------

    @Test
    void latest_afterOutOfOrderBatch_returnsNewestRecordedAt() {
        Driver driver = createDriver();
        Trip trip = createInProgressTrip(driver, LocalDate.of(2026, 8, 15));
        Instant base = Instant.now().minusSeconds(120).truncatedTo(ChronoUnit.MILLIS);
        Instant newest = base.plusSeconds(60);

        ResponseEntity<LocationBatchResponse> batch = postBatch(trip, driver.getUser(), List.of(
                point(40.2, 29.2, base.plusSeconds(30)),
                point(40.3, 29.3, newest),
                point(40.1, 29.1, base)), LocationBatchResponse.class);
        assertThat(batch.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(batch.getBody().accepted()).isEqualTo(3);

        ResponseEntity<LocationResponse> latest = restTemplate().exchange(
                "/api/tracking/trips/" + trip.getId() + "/latest", HttpMethod.GET,
                new HttpEntity<>(authHeaderFor(driver.getUser())), LocationResponse.class);

        assertThat(latest.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(latest.getBody().recordedAt()).isEqualTo(newest);
        assertThat(latest.getBody().lat()).isEqualTo(40.3);
        assertThat(latest.getBody().lng()).isEqualTo(29.3);
    }
}
