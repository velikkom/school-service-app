package com.okulservisi.backend.route;

import static org.assertj.core.api.Assertions.assertThat;

import com.okulservisi.backend.common.web.ApiError;
import com.okulservisi.backend.common.web.PageResponse;
import com.okulservisi.backend.route.dto.request.RouteCreateRequest;
import com.okulservisi.backend.route.dto.request.RouteUpdateRequest;
import com.okulservisi.backend.route.dto.response.RouteResponse;
import com.okulservisi.backend.route.entity.Route;
import com.okulservisi.backend.route.entity.RouteDirection;
import com.okulservisi.backend.school.entity.School;
import com.okulservisi.backend.school.repository.SchoolRepository;
import com.okulservisi.backend.support.AbstractOperationsTest;
import com.okulservisi.backend.trip.dto.response.DailyServiceEntryResponse;
import com.okulservisi.backend.user.entity.Role;
import com.okulservisi.backend.user.entity.User;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

/**
 * Sprint 4 (V23, 2026-12-17) — docs/API.md §7 "güzergâhın okulu" ve §26 okul alanları: güzergâh isteğe bağlı
 * bir okula bağlanır ({@code schoolId}; olmayan id 400), PATCH'te {@code clearSchool=true} bağı kaldırır
 * ({@code schoolId} ile birlikte 400). Yanıtta {@code schoolName}/{@code schoolLatitude}/{@code schoolLongitude}.
 */
class RouteSchoolTest extends AbstractOperationsTest {

    @Autowired private SchoolRepository schoolRepository;

    private School school(BigDecimal lat, BigDecimal lng) {
        School school = new School();
        school.setName("Rota Okulu " + UUID.randomUUID());
        school.setLatitude(lat);
        school.setLongitude(lng);
        school.setActive(true);
        return schoolRepository.save(school);
    }

    private School locatedSchool() {
        return school(new BigDecimal("38.455000"), new BigDecimal("27.210000"));
    }

    private <T> ResponseEntity<T> createRoute(User admin, Long schoolId, Class<T> type) {
        return restTemplate().exchange("/api/routes", HttpMethod.POST, new HttpEntity<>(new RouteCreateRequest(
                "Okullu Hat " + UUID.randomUUID(), RouteDirection.MORNING, LocalTime.of(8, 20), schoolId),
                auth(admin)), type);
    }

    private <T> ResponseEntity<T> patchRoute(User admin, long routeId, RouteUpdateRequest request, Class<T> type) {
        return restTemplate().exchange("/api/routes/" + routeId, HttpMethod.PATCH, new HttpEntity<>(request,
                auth(admin)), type);
    }

    private static void assertSchoolFields(RouteResponse r, School school) {
        assertThat(r.schoolId()).isEqualTo(school.getId());
        assertThat(r.schoolName()).isEqualTo(school.getName());
        assertThat(r.schoolLatitude()).isEqualTo(school.getLatitude() == null ? null : school.getLatitude().doubleValue());
        assertThat(r.schoolLongitude()).isEqualTo(school.getLongitude() == null ? null
                : school.getLongitude().doubleValue());
    }

    private static void assertNoSchool(RouteResponse r) {
        assertThat(r.schoolId()).isNull();
        assertThat(r.schoolName()).isNull();
        assertThat(r.schoolLatitude()).isNull();
        assertThat(r.schoolLongitude()).isNull();
    }

    @Test
    void create_withSchool_fillsSchoolFields_andGetReturnsThem() {
        User admin = user(Role.ADMIN);
        School school = locatedSchool();

        ResponseEntity<RouteResponse> created = createRoute(admin, school.getId(), RouteResponse.class);
        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertSchoolFields(created.getBody(), school);
        assertThat(created.getBody().schoolLatitude()).isEqualTo(38.455);
        assertThat(created.getBody().schoolLongitude()).isEqualTo(27.21);

        ResponseEntity<RouteResponse> fetched = restTemplate().exchange("/api/routes/" + created.getBody().id(),
                HttpMethod.GET, new HttpEntity<>(auth(admin)), RouteResponse.class);
        assertThat(fetched.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertSchoolFields(fetched.getBody(), school);
    }

    @Test
    void create_withoutSchool_hasNullSchoolFields_andSchoolWithoutLocation_hasNullCoordinates() {
        User admin = user(Role.ADMIN);
        ResponseEntity<RouteResponse> plain = createRoute(admin, null, RouteResponse.class);
        assertThat(plain.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertNoSchool(plain.getBody());

        School unlocated = school(null, null);
        ResponseEntity<RouteResponse> withUnlocated = createRoute(admin, unlocated.getId(), RouteResponse.class);
        assertThat(withUnlocated.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(withUnlocated.getBody().schoolId()).isEqualTo(unlocated.getId());
        assertThat(withUnlocated.getBody().schoolName()).isEqualTo(unlocated.getName());
        assertThat(withUnlocated.getBody().schoolLatitude()).isNull();
        assertThat(withUnlocated.getBody().schoolLongitude()).isNull();
    }

    @Test
    void create_withInactiveSchool_isAllowed() {
        User admin = user(Role.ADMIN);
        School inactive = locatedSchool();
        inactive.setActive(false);
        inactive = schoolRepository.save(inactive);

        ResponseEntity<RouteResponse> created = createRoute(admin, inactive.getId(), RouteResponse.class);
        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(created.getBody().schoolId()).isEqualTo(inactive.getId());
    }

    @Test
    void create_withUnknownSchool_returns400() {
        ResponseEntity<ApiError> response = createRoute(user(Role.ADMIN), 987_654_321L, ApiError.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().message()).isEqualTo("Belirtilen schoolId'ye sahip okul bulunamadı.");
    }

    @Test
    void patch_setsChangesAndClearsSchool_andOtherPatchesKeepIt() {
        User admin = user(Role.ADMIN);
        long routeId = createRoute(admin, null, RouteResponse.class).getBody().id();
        School first = locatedSchool();
        School second = school(new BigDecimal("41.010000"), new BigDecimal("28.970000"));

        ResponseEntity<RouteResponse> linked = patchRoute(admin, routeId,
                new RouteUpdateRequest(null, null, null, null, first.getId(), null), RouteResponse.class);
        assertThat(linked.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertSchoolFields(linked.getBody(), first);

        // Okul alanı olmayan PATCH bağa dokunmaz.
        ResponseEntity<RouteResponse> retimed = patchRoute(admin, routeId,
                new RouteUpdateRequest(null, null, null, LocalTime.of(8, 45)), RouteResponse.class);
        assertThat(retimed.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(retimed.getBody().targetTime()).isEqualTo(LocalTime.of(8, 45));
        assertSchoolFields(retimed.getBody(), first);

        ResponseEntity<RouteResponse> changed = patchRoute(admin, routeId,
                new RouteUpdateRequest(null, null, null, null, second.getId(), false), RouteResponse.class);
        assertThat(changed.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertSchoolFields(changed.getBody(), second);

        ResponseEntity<RouteResponse> cleared = patchRoute(admin, routeId,
                new RouteUpdateRequest(null, null, null, null, null, true), RouteResponse.class);
        assertThat(cleared.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertNoSchool(cleared.getBody());
        assertThat(routeRepository.findById(routeId).orElseThrow().getSchool()).isNull();
    }

    @Test
    void patch_invalidSchoolCombinations_return400_andLeaveLinkUnchanged() {
        User admin = user(Role.ADMIN);
        School school = locatedSchool();
        long routeId = createRoute(admin, school.getId(), RouteResponse.class).getBody().id();

        ResponseEntity<ApiError> both = patchRoute(admin, routeId,
                new RouteUpdateRequest(null, null, null, null, locatedSchool().getId(), true), ApiError.class);
        assertThat(both.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(both.getBody().message()).isEqualTo("clearSchool ile schoolId birlikte gönderilemez.");

        ResponseEntity<ApiError> unknown = patchRoute(admin, routeId,
                new RouteUpdateRequest("Yeni ad", null, null, null, 987_654_321L, null), ApiError.class);
        assertThat(unknown.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(unknown.getBody().message()).isEqualTo("Belirtilen schoolId'ye sahip okul bulunamadı.");

        ResponseEntity<RouteResponse> after = restTemplate().exchange("/api/routes/" + routeId, HttpMethod.GET,
                new HttpEntity<>(auth(admin)), RouteResponse.class);
        assertSchoolFields(after.getBody(), school);
        assertThat(after.getBody().name()).as("400'de kısmi güncelleme kalıcı olmamalı").isNotEqualTo("Yeni ad");
    }

    @Test
    void driverAssignedToTrip_seesSchoolFields_inDetailAndList() {
        Scenario s = scenario(RouteDirection.MORNING, today().plusDays(3));
        School school = locatedSchool();
        Route route = routeRepository.findById(s.route.getId()).orElseThrow();
        route.setSchool(school);
        routeRepository.save(route);

        User driverUser = s.driver.getUser();
        ResponseEntity<RouteResponse> detail = restTemplate().exchange("/api/routes/" + s.route.getId(),
                HttpMethod.GET, new HttpEntity<>(auth(driverUser)), RouteResponse.class);
        assertThat(detail.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertSchoolFields(detail.getBody(), school);

        ResponseEntity<PageResponse<RouteResponse>> list = restTemplate().exchange("/api/routes?size=100",
                HttpMethod.GET, new HttpEntity<>(auth(driverUser)), new ParameterizedTypeReference<>() {});
        assertThat(list.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(list.getBody().content()).filteredOn(r -> r.id().equals(s.route.getId())).singleElement()
                .satisfies(r -> assertSchoolFields(r, school));

        // Atanmamış şoför okullu güzergâhı göremez (kapsam değişmedi).
        ResponseEntity<ApiError> stranger = restTemplate().exchange("/api/routes/" + s.route.getId(), HttpMethod.GET,
                new HttpEntity<>(auth(driver().getUser())), ApiError.class);
        assertThat(stranger.getStatusCode().is4xxClientError()).isTrue();
    }

    @Test
    void dailyService_returnsSchoolFields_whenRouteHasLocatedSchool() {
        LocalDate today = today();
        Scenario s = scenario(RouteDirection.MORNING, today);
        School school = locatedSchool();
        Route route = routeRepository.findById(s.route.getId()).orElseThrow();
        route.setSchool(school);
        routeRepository.save(route);

        String url = "/api/students/" + s.student.getId() + "/daily-service?date=" + today;
        for (User viewer : new User[] {s.studentUser, s.parentUser, s.admin}) {
            DailyServiceEntryResponse[] entries = restTemplate().exchange(url, HttpMethod.GET,
                    new HttpEntity<>(auth(viewer)), DailyServiceEntryResponse[].class).getBody();
            assertThat(entries).as("viewer=%s", viewer.getRole()).hasSize(1);
            assertThat(entries[0].schoolName()).isEqualTo(school.getName());
            assertThat(entries[0].schoolLatitude()).isEqualTo(38.455);
            assertThat(entries[0].schoolLongitude()).isEqualTo(27.21);
        }
    }

    @Test
    void dailyService_schoolFieldsNull_withoutSchool_andCoordinatesNull_forUnlocatedSchool() {
        LocalDate today = today();
        Scenario plain = scenario(RouteDirection.MORNING, today);
        DailyServiceEntryResponse[] noSchool = restTemplate().exchange(
                "/api/students/" + plain.student.getId() + "/daily-service?date=" + today, HttpMethod.GET,
                new HttpEntity<>(auth(plain.parentUser)), DailyServiceEntryResponse[].class).getBody();
        assertThat(noSchool).hasSize(1);
        assertThat(noSchool[0].schoolName()).isNull();
        assertThat(noSchool[0].schoolLatitude()).isNull();
        assertThat(noSchool[0].schoolLongitude()).isNull();

        Scenario unlocated = scenario(RouteDirection.AFTERNOON, today);
        School school = school(null, null);
        Route route = routeRepository.findById(unlocated.route.getId()).orElseThrow();
        route.setSchool(school);
        routeRepository.save(route);
        DailyServiceEntryResponse[] entries = restTemplate().exchange(
                "/api/students/" + unlocated.student.getId() + "/daily-service?date=" + today, HttpMethod.GET,
                new HttpEntity<>(auth(unlocated.parentUser)), DailyServiceEntryResponse[].class).getBody();
        assertThat(entries).hasSize(1);
        assertThat(entries[0].schoolName()).isEqualTo(school.getName());
        assertThat(entries[0].schoolLatitude()).isNull();
        assertThat(entries[0].schoolLongitude()).isNull();
    }
}
