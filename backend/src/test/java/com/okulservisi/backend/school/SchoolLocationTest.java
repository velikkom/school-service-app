package com.okulservisi.backend.school;

import static org.assertj.core.api.Assertions.assertThat;

import com.okulservisi.backend.auth.security.JwtService;
import com.okulservisi.backend.common.web.ApiError;
import com.okulservisi.backend.common.web.PageResponse;
import com.okulservisi.backend.school.dto.request.SchoolCreateRequest;
import com.okulservisi.backend.school.dto.request.SchoolUpdateRequest;
import com.okulservisi.backend.school.dto.response.SchoolResponse;
import com.okulservisi.backend.school.entity.School;
import com.okulservisi.backend.school.repository.SchoolRepository;
import com.okulservisi.backend.support.AbstractIntegrationTest;
import com.okulservisi.backend.support.TestUsers;
import com.okulservisi.backend.user.entity.Role;
import com.okulservisi.backend.user.entity.User;
import com.okulservisi.backend.user.repository.UserRepository;
import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * Sprint 4 (V23, 2026-12-17) — docs/API.md §20 "okul konumu": isteğe bağlı {@code latitude}/{@code longitude}
 * (ikisi birlikte, aralık denetimli), PATCH'te {@code clearLocation=true} konumu siler (koordinatla birlikte 400).
 */
class SchoolLocationTest extends AbstractIntegrationTest {

    @Autowired private UserRepository userRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JwtService jwtService;
    @Autowired private SchoolRepository schoolRepository;

    private HttpHeaders auth(User user) {
        HttpHeaders headers = new HttpHeaders();
        headers.set("Authorization", "Bearer " + jwtService.generateAccessToken(user.getId(), user.getEmail(), user.getRole()));
        return headers;
    }

    private User admin() {
        return TestUsers.createUser(userRepository, passwordEncoder, Role.ADMIN, true);
    }

    private String uniqueName(String prefix) {
        return prefix + " " + UUID.randomUUID();
    }

    private <T> ResponseEntity<T> create(User admin, SchoolCreateRequest request, Class<T> type) {
        return restTemplate().exchange("/api/schools", HttpMethod.POST, new HttpEntity<>(request, auth(admin)), type);
    }

    private <T> ResponseEntity<T> patch(User admin, long id, SchoolUpdateRequest request, Class<T> type) {
        return restTemplate().exchange("/api/schools/" + id, HttpMethod.PATCH, new HttpEntity<>(request, auth(admin)),
                type);
    }

    private static SchoolUpdateRequest location(BigDecimal lat, BigDecimal lng, Boolean clear) {
        return new SchoolUpdateRequest(null, null, null, null, lat, lng, clear);
    }

    @Test
    void create_withLocation_roundTripsAsDouble_andGetReturnsIt() {
        User admin = admin();
        ResponseEntity<SchoolResponse> created = create(admin, new SchoolCreateRequest(uniqueName("Konumlu Okul"),
                "Bornova", null, new BigDecimal("38.462100"), new BigDecimal("27.215300")), SchoolResponse.class);

        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(created.getBody().latitude()).isEqualTo(38.4621);
        assertThat(created.getBody().longitude()).isEqualTo(27.2153);

        School stored = schoolRepository.findById(created.getBody().id()).orElseThrow();
        assertThat(stored.getLatitude()).isEqualByComparingTo("38.4621");
        assertThat(stored.getLongitude()).isEqualByComparingTo("27.2153");

        ResponseEntity<SchoolResponse> fetched = restTemplate().exchange("/api/schools/" + created.getBody().id(),
                HttpMethod.GET, new HttpEntity<>(auth(admin)), SchoolResponse.class);
        assertThat(fetched.getBody().latitude()).isEqualTo(38.4621);
        assertThat(fetched.getBody().longitude()).isEqualTo(27.2153);
    }

    @Test
    void create_withoutLocation_returnsNullCoordinates() {
        ResponseEntity<SchoolResponse> created = create(admin(), new SchoolCreateRequest(uniqueName("Konumsuz Okul"),
                null, null), SchoolResponse.class);

        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(created.getBody().latitude()).isNull();
        assertThat(created.getBody().longitude()).isNull();
    }

    @Test
    void create_withOnlyOneCoordinate_returns400() {
        User admin = admin();
        ResponseEntity<ApiError> onlyLat = create(admin, new SchoolCreateRequest(uniqueName("Yarım"), null, null,
                new BigDecimal("38.4"), null), ApiError.class);
        assertThat(onlyLat.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(onlyLat.getBody().message()).isEqualTo("Enlem ve boylam birlikte gönderilmelidir.");

        ResponseEntity<ApiError> onlyLng = create(admin, new SchoolCreateRequest(uniqueName("Yarım"), null, null,
                null, new BigDecimal("27.2")), ApiError.class);
        assertThat(onlyLng.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(onlyLng.getBody().message()).isEqualTo("Enlem ve boylam birlikte gönderilmelidir.");
    }

    @Test
    void create_withOutOfRangeCoordinates_returns400WithFieldMessages() {
        User admin = admin();
        ResponseEntity<ApiError> badLat = create(admin, new SchoolCreateRequest(uniqueName("Aralık"), null, null,
                new BigDecimal("90.5"), new BigDecimal("27")), ApiError.class);
        assertThat(badLat.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(badLat.getBody().fieldErrors()).extracting(ApiError.FieldErrorItem::message)
                .contains("Enlem -90 ile 90 arasında olmalıdır.");

        ResponseEntity<ApiError> badLng = create(admin, new SchoolCreateRequest(uniqueName("Aralık"), null, null,
                new BigDecimal("38"), new BigDecimal("-180.1")), ApiError.class);
        assertThat(badLng.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(badLng.getBody().fieldErrors()).extracting(ApiError.FieldErrorItem::message)
                .contains("Boylam -180 ile 180 arasında olmalıdır.");

        // Sınır değerler geçerlidir.
        ResponseEntity<SchoolResponse> edge = create(admin, new SchoolCreateRequest(uniqueName("Sınır"), null, null,
                new BigDecimal("-90"), new BigDecimal("180")), SchoolResponse.class);
        assertThat(edge.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(edge.getBody().latitude()).isEqualTo(-90.0);
        assertThat(edge.getBody().longitude()).isEqualTo(180.0);
    }

    @Test
    void patch_setsMovesAndClearsLocation_andOtherPatchesKeepIt() {
        User admin = admin();
        long id = create(admin, new SchoolCreateRequest(uniqueName("Güncellenecek"), null, null), SchoolResponse.class)
                .getBody().id();

        ResponseEntity<SchoolResponse> set = patch(admin, id, location(new BigDecimal("38.4"), new BigDecimal("27.1"),
                null), SchoolResponse.class);
        assertThat(set.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(set.getBody().latitude()).isEqualTo(38.4);
        assertThat(set.getBody().longitude()).isEqualTo(27.1);

        // Konum alanı olmayan PATCH konuma dokunmaz.
        ResponseEntity<SchoolResponse> renamed = patch(admin, id, new SchoolUpdateRequest(null, "Yeni adres", null,
                null), SchoolResponse.class);
        assertThat(renamed.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(renamed.getBody().address()).isEqualTo("Yeni adres");
        assertThat(renamed.getBody().latitude()).isEqualTo(38.4);

        ResponseEntity<SchoolResponse> moved = patch(admin, id, location(new BigDecimal("38.470001"),
                new BigDecimal("27.220002"), false), SchoolResponse.class);
        assertThat(moved.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(moved.getBody().latitude()).isEqualTo(38.470001);
        assertThat(moved.getBody().longitude()).isEqualTo(27.220002);

        ResponseEntity<SchoolResponse> cleared = patch(admin, id, location(null, null, true), SchoolResponse.class);
        assertThat(cleared.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(cleared.getBody().latitude()).isNull();
        assertThat(cleared.getBody().longitude()).isNull();
        School stored = schoolRepository.findById(id).orElseThrow();
        assertThat(stored.getLatitude()).isNull();
        assertThat(stored.getLongitude()).isNull();
    }

    @Test
    void patch_invalidLocationCombinations_return400_andLeaveLocationUnchanged() {
        User admin = admin();
        long id = create(admin, new SchoolCreateRequest(uniqueName("Geçersiz PATCH"), null, null,
                new BigDecimal("38.4"), new BigDecimal("27.1")), SchoolResponse.class).getBody().id();

        ResponseEntity<ApiError> clearWithCoords = patch(admin, id, location(new BigDecimal("38.5"),
                new BigDecimal("27.2"), true), ApiError.class);
        assertThat(clearWithCoords.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(clearWithCoords.getBody().message()).isEqualTo("clearLocation ile enlem/boylam birlikte gönderilemez.");

        ResponseEntity<ApiError> clearWithLat = patch(admin, id, location(new BigDecimal("38.5"), null, true),
                ApiError.class);
        assertThat(clearWithLat.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

        ResponseEntity<ApiError> onlyLng = patch(admin, id, location(null, new BigDecimal("27.2"), null),
                ApiError.class);
        assertThat(onlyLng.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(onlyLng.getBody().message()).isEqualTo("Enlem ve boylam birlikte gönderilmelidir.");

        ResponseEntity<ApiError> outOfRange = patch(admin, id, location(new BigDecimal("-91"), new BigDecimal("27"),
                null), ApiError.class);
        assertThat(outOfRange.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(outOfRange.getBody().fieldErrors()).extracting(ApiError.FieldErrorItem::message)
                .contains("Enlem -90 ile 90 arasında olmalıdır.");

        ResponseEntity<ApiError> lngOutOfRange = patch(admin, id, location(new BigDecimal("38"),
                new BigDecimal("181"), null), ApiError.class);
        assertThat(lngOutOfRange.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(lngOutOfRange.getBody().fieldErrors()).extracting(ApiError.FieldErrorItem::message)
                .contains("Boylam -180 ile 180 arasında olmalıdır.");

        School stored = schoolRepository.findById(id).orElseThrow();
        assertThat(stored.getLatitude()).isEqualByComparingTo("38.4");
        assertThat(stored.getLongitude()).isEqualByComparingTo("27.1");
    }

    @Test
    void parent_canReadCoordinates_inDetailAndList() {
        User admin = admin();
        String name = uniqueName("Veli Konum Okulu");
        long id = create(admin, new SchoolCreateRequest(name, null, null, new BigDecimal("41.0082"),
                new BigDecimal("28.9784")), SchoolResponse.class).getBody().id();
        User parent = TestUsers.createUser(userRepository, passwordEncoder, Role.PARENT, true);

        ResponseEntity<SchoolResponse> detail = restTemplate().exchange("/api/schools/" + id, HttpMethod.GET,
                new HttpEntity<>(auth(parent)), SchoolResponse.class);
        assertThat(detail.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(detail.getBody().latitude()).isEqualTo(41.0082);
        assertThat(detail.getBody().longitude()).isEqualTo(28.9784);

        ResponseEntity<PageResponse<SchoolResponse>> list = restTemplate().exchange(
                "/api/schools?q=" + name + "&size=50", HttpMethod.GET, new HttpEntity<>(auth(parent)),
                new ParameterizedTypeReference<>() {});
        assertThat(list.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(list.getBody().content()).singleElement().satisfies(s -> {
            assertThat(s.id()).isEqualTo(id);
            assertThat(s.latitude()).isEqualTo(41.0082);
            assertThat(s.longitude()).isEqualTo(28.9784);
        });
    }

    @Test
    void parent_cannotPatchLocation() {
        User admin = admin();
        long id = create(admin, new SchoolCreateRequest(uniqueName("Veli Patch Konum"), null, null), SchoolResponse.class)
                .getBody().id();
        User parent = TestUsers.createUser(userRepository, passwordEncoder, Role.PARENT, true);

        ResponseEntity<ApiError> forbidden = patch(parent, id, location(new BigDecimal("38"), new BigDecimal("27"),
                null), ApiError.class);
        assertThat(forbidden.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(schoolRepository.findById(id).orElseThrow().getLatitude()).isNull();
    }
}
