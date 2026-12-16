package com.okulservisi.backend.vehicle;

import static org.assertj.core.api.Assertions.assertThat;

import com.okulservisi.backend.auth.security.JwtService;
import com.okulservisi.backend.common.web.ApiError;
import com.okulservisi.backend.driver.dto.request.DriverVehiclesRequest;
import com.okulservisi.backend.driver.entity.Driver;
import com.okulservisi.backend.driver.repository.DriverRepository;
import com.okulservisi.backend.support.AbstractIntegrationTest;
import com.okulservisi.backend.support.TestUsers;
import com.okulservisi.backend.user.entity.Role;
import com.okulservisi.backend.user.entity.User;
import com.okulservisi.backend.user.repository.UserRepository;
import com.okulservisi.backend.vehicle.dto.request.VehicleCreateRequest;
import com.okulservisi.backend.vehicle.dto.request.VehicleUpdateRequest;
import com.okulservisi.backend.vehicle.dto.response.VehicleResponse;
import com.okulservisi.backend.vehicle.entity.Vehicle;
import com.okulservisi.backend.vehicle.entity.VehicleOwnershipType;
import com.okulservisi.backend.route.entity.Route;
import com.okulservisi.backend.route.entity.RouteDirection;
import com.okulservisi.backend.route.repository.RouteRepository;
import java.util.Map;
import com.okulservisi.backend.vehicle.repository.VehicleRepository;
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
 * Araç–şoför sabit ataması (2026-12-13, V21): her aracın en fazla bir sabit şoförü; bir şoföre birden çok
 * araç. Araç tarafı ({@code assignedDriverId}/{@code removeAssignedDriver}) ve şoför tarafı
 * ({@code PUT /api/drivers/{id}/vehicles}) aynı kolonu günceller.
 */
class VehicleDriverAssignmentTest extends AbstractIntegrationTest {

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private DriverRepository driverRepository;

    @Autowired
    private VehicleRepository vehicleRepository;

    @Autowired
    private RouteRepository routeRepository;

    private HttpHeaders auth(User user) {
        HttpHeaders headers = new HttpHeaders();
        headers.set("Authorization", "Bearer " + jwtService.generateAccessToken(user.getId(), user.getEmail(), user.getRole()));
        return headers;
    }

    private User admin() {
        return TestUsers.createUser(userRepository, passwordEncoder, Role.ADMIN, true);
    }

    private Driver driver(boolean active) {
        User user = TestUsers.createUser(userRepository, passwordEncoder, Role.DRIVER, true);
        Driver d = new Driver();
        d.setUser(user);
        d.setLicenseNo("LIC-" + UUID.randomUUID());
        d.setActive(active);
        return driverRepository.save(d);
    }

    private Vehicle vehicle(boolean active) {
        Vehicle v = new Vehicle();
        v.setPlate("AS-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        v.setCapacity(16);
        v.setActive(active);
        return vehicleRepository.save(v);
    }

    private ResponseEntity<VehicleResponse> patch(User admin, Long vehicleId, VehicleUpdateRequest body) {
        return restTemplate().exchange("/api/vehicles/" + vehicleId, HttpMethod.PATCH, new HttpEntity<>(body, auth(admin)), VehicleResponse.class);
    }

    private ResponseEntity<VehicleResponse[]> putVehicles(User admin, Long driverId, List<Long> ids) {
        return restTemplate().exchange("/api/drivers/" + driverId + "/vehicles", HttpMethod.PUT,
                new HttpEntity<>(new DriverVehiclesRequest(ids), auth(admin)), VehicleResponse[].class);
    }

    @Test
    void create_withAssignedDriver_returnsAssignedDriverId() {
        User admin = admin();
        Driver d = driver(true);
        String plate = "35 AS " + (System.nanoTime() % 100_000L);
        ResponseEntity<VehicleResponse> res = restTemplate().exchange("/api/vehicles", HttpMethod.POST,
                new HttpEntity<>(new VehicleCreateRequest(plate, 14, "Sprinter", d.getId(), null), auth(admin)), VehicleResponse.class);

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(res.getBody().assignedDriverId()).isEqualTo(d.getId());
    }

    @Test
    void patch_assignChangeAndRemoveDriver() {
        User admin = admin();
        Driver first = driver(true);
        Driver second = driver(true);
        Vehicle v = vehicle(true);

        assertThat(patch(admin, v.getId(), new VehicleUpdateRequest(null, null, null, null, first.getId(), null, null)).getBody().assignedDriverId())
                .isEqualTo(first.getId());
        assertThat(patch(admin, v.getId(), new VehicleUpdateRequest(null, null, null, null, second.getId(), null, null)).getBody().assignedDriverId())
                .isEqualTo(second.getId());
        // Atamaya dokunmayan PATCH atamayı korur.
        assertThat(patch(admin, v.getId(), new VehicleUpdateRequest(null, 18, null, null, null, null, null)).getBody().assignedDriverId())
                .isEqualTo(second.getId());
        assertThat(patch(admin, v.getId(), new VehicleUpdateRequest(null, null, null, null, null, true, null)).getBody().assignedDriverId())
                .isNull();
    }

    @Test
    void patch_inactiveDriver_returns409_andBothFields_returns400() {
        User admin = admin();
        Vehicle v = vehicle(true);
        ResponseEntity<ApiError> inactive = restTemplate().exchange("/api/vehicles/" + v.getId(), HttpMethod.PATCH,
                new HttpEntity<>(new VehicleUpdateRequest(null, null, null, null, driver(false).getId(), null, null), auth(admin)), ApiError.class);
        assertThat(inactive.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);

        ResponseEntity<ApiError> both = restTemplate().exchange("/api/vehicles/" + v.getId(), HttpMethod.PATCH,
                new HttpEntity<>(new VehicleUpdateRequest(null, null, null, null, driver(true).getId(), true, null), auth(admin)), ApiError.class);
        assertThat(both.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void putDriverVehicles_assignsMany_movesFromOtherDriver_andUnassignsOmitted() {
        User admin = admin();
        Driver d = driver(true);
        Driver other = driver(true);
        Vehicle a = vehicle(true);
        Vehicle b = vehicle(true);
        Vehicle c = vehicle(true);
        putVehicles(admin, other.getId(), List.of(c.getId()));

        ResponseEntity<VehicleResponse[]> res = putVehicles(admin, d.getId(), List.of(a.getId(), b.getId(), c.getId()));
        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(res.getBody()).extracting(VehicleResponse::id).containsExactly(a.getId(), b.getId(), c.getId());
        assertThat(putVehicles(admin, other.getId(), List.of(c.getId())).getBody()).hasSize(1); // c geri devredilir

        ResponseEntity<VehicleResponse[]> narrowed = putVehicles(admin, d.getId(), List.of(a.getId()));
        assertThat(narrowed.getBody()).extracting(VehicleResponse::id).containsExactly(a.getId());
        assertThat(vehicleRepository.findById(b.getId()).orElseThrow().getAssignedDriver()).isNull();

        ResponseEntity<VehicleResponse[]> listed = restTemplate().exchange("/api/drivers/" + d.getId() + "/vehicles",
                HttpMethod.GET, new HttpEntity<>(auth(admin)), VehicleResponse[].class);
        assertThat(listed.getBody()).extracting(VehicleResponse::assignedDriverId).containsOnly(d.getId());

        assertThat(putVehicles(admin, d.getId(), List.of()).getBody()).isEmpty();
    }

    @Test
    void putDriverVehicles_inactiveVehicle_returns409_unknownDriver_returns404_asDriver_returns403() {
        User admin = admin();
        Driver d = driver(true);
        ResponseEntity<ApiError> inactive = restTemplate().exchange("/api/drivers/" + d.getId() + "/vehicles", HttpMethod.PUT,
                new HttpEntity<>(new DriverVehiclesRequest(List.of(vehicle(false).getId())), auth(admin)), ApiError.class);
        assertThat(inactive.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);

        ResponseEntity<ApiError> missing = restTemplate().exchange("/api/drivers/99999999/vehicles", HttpMethod.PUT,
                new HttpEntity<>(new DriverVehiclesRequest(List.of()), auth(admin)), ApiError.class);
        assertThat(missing.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);

        ResponseEntity<ApiError> forbidden = restTemplate().exchange("/api/drivers/" + d.getId() + "/vehicles", HttpMethod.PUT,
                new HttpEntity<>(new DriverVehiclesRequest(List.of()), auth(d.getUser())), ApiError.class);
        assertThat(forbidden.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void mine_withoutTrips_fallsBackToActiveAssignedVehicle() {
        User admin = admin();
        Driver d = driver(true);
        Vehicle v = vehicle(true);
        putVehicles(admin, d.getId(), List.of(v.getId()));

        ResponseEntity<VehicleResponse> res = restTemplate().exchange("/api/vehicles/mine", HttpMethod.GET,
                new HttpEntity<>(auth(d.getUser())), VehicleResponse.class);
        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(res.getBody().id()).isEqualTo(v.getId());
    }

    // ---- Şoförüyle kiralık araç ----

    private ResponseEntity<ApiError> createRented(User admin, Long driverId) {
        String plate = "16 KR " + (System.nanoTime() % 100_000L);
        return restTemplate().exchange("/api/vehicles", HttpMethod.POST, new HttpEntity<>(
                new VehicleCreateRequest(plate, 14, null, driverId, VehicleOwnershipType.RENTED_WITH_DRIVER), auth(admin)), ApiError.class);
    }

    private Vehicle rentedVehicle(Driver d) {
        Vehicle v = vehicle(true);
        v.setOwnershipType(VehicleOwnershipType.RENTED_WITH_DRIVER);
        v.setAssignedDriver(d);
        return vehicleRepository.save(v);
    }

    @Test
    void rented_requiresDriver_andDriverMustHaveNoOtherVehicle() {
        User admin = admin();
        assertThat(createRented(admin, null).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

        Driver busy = driver(true);
        putVehicles(admin, busy.getId(), List.of(vehicle(true).getId()));
        assertThat(createRented(admin, busy.getId()).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);

        Driver free = driver(true);
        String plate = "16 KR " + (System.nanoTime() % 100_000L);
        ResponseEntity<VehicleResponse> ok = restTemplate().exchange("/api/vehicles", HttpMethod.POST, new HttpEntity<>(
                new VehicleCreateRequest(plate, 14, null, free.getId(), VehicleOwnershipType.RENTED_WITH_DRIVER), auth(admin)), VehicleResponse.class);
        assertThat(ok.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(ok.getBody().ownershipType()).isEqualTo(VehicleOwnershipType.RENTED_WITH_DRIVER);
        assertThat(ok.getBody().assignedDriverId()).isEqualTo(free.getId());

        // Kiralık aracın şoförü kaldırılamaz; şirket aracına da atanamaz.
        ResponseEntity<ApiError> remove = restTemplate().exchange("/api/vehicles/" + ok.getBody().id(), HttpMethod.PATCH,
                new HttpEntity<>(new VehicleUpdateRequest(null, null, null, null, null, true, null), auth(admin)), ApiError.class);
        assertThat(remove.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        ResponseEntity<ApiError> toCompany = restTemplate().exchange("/api/vehicles/" + vehicle(true).getId(), HttpMethod.PATCH,
                new HttpEntity<>(new VehicleUpdateRequest(null, null, null, null, free.getId(), null, null), auth(admin)), ApiError.class);
        assertThat(toCompany.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void patch_companyToRented_andBack() {
        User admin = admin();
        Driver d = driver(true);
        Vehicle v = vehicle(true);
        VehicleResponse rented = patch(admin, v.getId(),
                new VehicleUpdateRequest(null, null, null, null, d.getId(), null, VehicleOwnershipType.RENTED_WITH_DRIVER)).getBody();
        assertThat(rented.ownershipType()).isEqualTo(VehicleOwnershipType.RENTED_WITH_DRIVER);
        VehicleResponse company = patch(admin, v.getId(),
                new VehicleUpdateRequest(null, null, null, null, null, null, VehicleOwnershipType.COMPANY)).getBody();
        assertThat(company.ownershipType()).isEqualTo(VehicleOwnershipType.COMPANY);
        assertThat(company.assignedDriverId()).isEqualTo(d.getId());
    }

    @Test
    void putDriverVehicles_rentedRules() {
        User admin = admin();
        Driver rentedDriver = driver(true);
        Vehicle rented = rentedVehicle(rentedDriver);
        // Kiralık şoföre başka araç eklenemez, kiralık aracı listeden çıkarılamaz; aynı küme serbest.
        assertThat(restTemplate().exchange("/api/drivers/" + rentedDriver.getId() + "/vehicles", HttpMethod.PUT,
                new HttpEntity<>(new DriverVehiclesRequest(List.of(rented.getId(), vehicle(true).getId())), auth(admin)), ApiError.class)
                .getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(restTemplate().exchange("/api/drivers/" + rentedDriver.getId() + "/vehicles", HttpMethod.PUT,
                new HttpEntity<>(new DriverVehiclesRequest(List.of()), auth(admin)), ApiError.class)
                .getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(putVehicles(admin, rentedDriver.getId(), List.of(rented.getId())).getStatusCode()).isEqualTo(HttpStatus.OK);
        // Başka şoför kiralık aracı devralamaz.
        assertThat(restTemplate().exchange("/api/drivers/" + driver(true).getId() + "/vehicles", HttpMethod.PUT,
                new HttpEntity<>(new DriverVehiclesRequest(List.of(rented.getId())), auth(admin)), ApiError.class)
                .getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void trip_rentedVehicleAcceptsSubstituteDriver() {
        // Kullanıcı kararı: kiralık aracın şoförü gelemezse o seferde yerine başka şoför yazılabilir.
        User admin = admin();
        Driver rentedDriver = driver(true);
        Vehicle rented = rentedVehicle(rentedDriver);
        Driver substitute = driver(true);
        Route route = new Route();
        route.setName("Kiralık " + UUID.randomUUID());
        route.setDirection(RouteDirection.MORNING);
        route.setActive(true);
        route = routeRepository.save(route);

        assertThat(postTrip(admin, route, rented, substitute, "2026-09-01").getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(postTrip(admin, route, rented, rentedDriver, "2026-09-02").getStatusCode()).isEqualTo(HttpStatus.OK);
        // Sabit atama değişmez.
        assertThat(vehicleRepository.findById(rented.getId()).orElseThrow().getAssignedDriver().getId()).isEqualTo(rentedDriver.getId());
    }

    private ResponseEntity<String> postTrip(User admin, Route route, Vehicle v, Driver d, String date) {
        Map<String, Object> body = Map.of("routeId", route.getId(), "vehicleId", v.getId(), "driverId", d.getId(),
                "businessDate", date, "direction", route.getDirection().name());
        return restTemplate().exchange("/api/trips", HttpMethod.POST, new HttpEntity<>(body, auth(admin)), String.class);
    }
}
