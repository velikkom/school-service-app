package com.okulservisi.backend.trip;

import static org.assertj.core.api.Assertions.assertThat;

import com.okulservisi.backend.common.web.ApiError;
import com.okulservisi.backend.driver.entity.Driver;
import com.okulservisi.backend.route.entity.Route;
import com.okulservisi.backend.route.entity.RouteDirection;
import com.okulservisi.backend.route.entity.Stop;
import com.okulservisi.backend.support.AbstractOperationsTest;
import com.okulservisi.backend.trip.dto.request.TripCreateRequest;
import com.okulservisi.backend.trip.dto.request.TripUpdateRequest;
import com.okulservisi.backend.trip.dto.response.TripResponse;
import com.okulservisi.backend.user.entity.Role;
import com.okulservisi.backend.user.entity.User;
import com.okulservisi.backend.vehicle.entity.Vehicle;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

/**
 * Sprint 10 — docs/API.md §9 "2026-12-21 (Sprint 10): aralık hesabı düzeltildi". Sefer çakışma aralığı:
 * {@code plannedStartTime} varsa {@code [çıkış, çıkış + güzergâh süresi]} (süre = durak saatleri + hedef saatin
 * en geçi − en erkeni; en az iki farklı saat yoksa 60 dk; 23:59'da kesilir), yoksa güzergâh saatlerinin en
 * erkeni–en geçi, o da yoksa aynı yön = çakışma. Gerçek PostgreSQL (Testcontainers), HTTP uçları üzerinden.
 *
 * <p>Her test kendi araç/şoför/hostesini oluşturur; tarih her testte farklıdır (paylaşılan DB'de karışmaz).
 */
class TripOverlapWindowTest extends AbstractOperationsTest {

    private User admin;

    private User admin() {
        if (admin == null) {
            admin = user(Role.ADMIN);
        }
        return admin;
    }

    /** Verilen durak saatleri ve hedef saatle (null olabilir) güzergâh. */
    private Route timedRoute(RouteDirection direction, LocalTime targetTime, LocalTime... stopTimes) {
        Route route = route(direction);
        if (targetTime != null) {
            route.setTargetTime(targetTime);
            route = routeRepository.save(route);
        }
        int seq = 1;
        for (LocalTime time : stopTimes) {
            Stop stop = new Stop();
            stop.setRoute(route);
            stop.setName("Durak " + seq + " " + UUID.randomUUID().toString().substring(0, 4));
            stop.setSequenceNo(seq++);
            stop.setPlannedTime(time);
            stopRepository.save(stop);
        }
        return route;
    }

    private ResponseEntity<String> create(Route route, Vehicle vehicle, Driver driver, LocalDate date,
            LocalTime plannedStart) {
        TripCreateRequest request = plannedStart == null
                ? new TripCreateRequest(route.getId(), vehicle.getId(), driver.getId(), null, date, route.getDirection())
                : new TripCreateRequest(route.getId(), vehicle.getId(), driver.getId(), null, date,
                        route.getDirection(), plannedStart);
        return restTemplate().exchange("/api/trips", HttpMethod.POST, new HttpEntity<>(request, auth(admin())),
                String.class);
    }

    private ResponseEntity<ApiError> createExpectingError(Route route, Vehicle vehicle, Driver driver, LocalDate date,
            LocalTime plannedStart) {
        TripCreateRequest request = plannedStart == null
                ? new TripCreateRequest(route.getId(), vehicle.getId(), driver.getId(), null, date, route.getDirection())
                : new TripCreateRequest(route.getId(), vehicle.getId(), driver.getId(), null, date,
                        route.getDirection(), plannedStart);
        return restTemplate().exchange("/api/trips", HttpMethod.POST, new HttpEntity<>(request, auth(admin())),
                ApiError.class);
    }

    @Test
    void afternoonPlannedCollectionTrip_doesNotBlockMorningTrip_ofSameDriver() {
        // Sprint 8 denemesinde bulunan hata: 16:00'ya planlanan Toplama (MORNING) seferi, durak saatleri 07:00–08:00
        // olduğu için eski hesapta 07:00–16:00'ı kapatıyordu.
        LocalDate date = LocalDate.of(2027, 3, 1);
        Driver driver = driver();
        Route collection = timedRoute(RouteDirection.MORNING, LocalTime.of(8, 0), LocalTime.of(7, 0), LocalTime.of(7, 30));
        Route morning = timedRoute(RouteDirection.MORNING, LocalTime.of(7, 45), LocalTime.of(7, 0), LocalTime.of(7, 20));

        assertThat(create(collection, vehicle(), driver, date, LocalTime.of(16, 0)).getStatusCode())
                .isEqualTo(HttpStatus.OK);
        // 16:00 seferinin aralığı 16:00–17:00 (süre 60 dk); 07:00–07:45 seferi açılabilir.
        assertThat(create(morning, vehicle(), driver, date, LocalTime.of(7, 0)).getStatusCode())
                .isEqualTo(HttpStatus.OK);

        // Ama 16:30'a planlanan üçüncü sefer 16:00–17:00 ile çakışır; mesaj biçimi değişmedi.
        ResponseEntity<ApiError> clash = createExpectingError(morning, vehicle(), driver, date, LocalTime.of(16, 30));
        assertThat(clash.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(clash.getBody().message()).isEqualTo(
                "Bu şoför, bu tarihte saatleri çakışan (16:00–17:00) başka bir sefere atanmış.");
    }

    @Test
    void routeDurationIsMaxMinusMin_ofStopTimesAndTargetTime() {
        // Süre = 07:00..07:50 = 50 dk (hedef saat dahil); 09:00 çıkış → 09:00–09:50.
        LocalDate date = LocalDate.of(2027, 3, 2);
        Vehicle vehicle = vehicle();
        Route route = timedRoute(RouteDirection.AFTERNOON, LocalTime.of(7, 50), LocalTime.of(7, 0), LocalTime.of(7, 20));
        Route plain = timedRoute(RouteDirection.AFTERNOON, null); // saat yok → 60 dk

        assertThat(create(route, vehicle, driver(), date, LocalTime.of(9, 0)).getStatusCode()).isEqualTo(HttpStatus.OK);
        // 09:50 sınırı kapsayıcı: 09:50'de başlayan sefer çakışır.
        assertThat(createExpectingError(plain, vehicle, driver(), date, LocalTime.of(9, 50)).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);
        assertThat(create(plain, vehicle, driver(), date, LocalTime.of(9, 51)).getStatusCode())
                .isEqualTo(HttpStatus.OK);
        // 08:00 çıkışlı 60 dk sefer 08:00–09:00 → 09:00'da başlayanla sınırda çakışır.
        assertThat(createExpectingError(plain, vehicle, driver(), date, LocalTime.of(8, 0)).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);
        // 07:59–08:59 → 09:00 seferine değmez.
        assertThat(create(plain, vehicle, driver(), date, LocalTime.of(7, 59)).getStatusCode())
                .isEqualTo(HttpStatus.OK);
    }

    @Test
    void withoutTwoDistinctRouteTimes_defaultDurationIs60Minutes() {
        LocalDate date = LocalDate.of(2027, 3, 3);
        Vehicle vehicle = vehicle();
        // Tek durak saati + aynı hedef saat = tek farklı saat → 60 dk.
        Route single = timedRoute(RouteDirection.MORNING, LocalTime.of(8, 0), LocalTime.of(8, 0));
        Route empty = timedRoute(RouteDirection.MORNING, null);

        assertThat(create(single, vehicle, driver(), date, LocalTime.of(10, 0)).getStatusCode())
                .isEqualTo(HttpStatus.OK);
        ResponseEntity<ApiError> atEnd = createExpectingError(empty, vehicle, driver(), date, LocalTime.of(11, 0));
        assertThat(atEnd.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(atEnd.getBody().message()).contains("Bu araç").contains("(10:00–11:00)");
        assertThat(create(empty, vehicle, driver(), date, LocalTime.of(11, 1)).getStatusCode())
                .isEqualTo(HttpStatus.OK);
        // Durak/hedef saati hiç olmayan güzergâh da 60 dk: 11:01–12:01.
        assertThat(createExpectingError(empty, vehicle, driver(), date, LocalTime.of(12, 1)).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);
        assertThat(create(empty, vehicle, driver(), date, LocalTime.of(12, 2)).getStatusCode())
                .isEqualTo(HttpStatus.OK);
    }

    @Test
    void windowEndIsCappedAt2359_andDoesNotWrapPastMidnight() {
        LocalDate date = LocalDate.of(2027, 3, 4);
        Driver driver = driver();
        Route twoHours = timedRoute(RouteDirection.AFTERNOON, null, LocalTime.of(15, 0), LocalTime.of(17, 0));
        Route empty = timedRoute(RouteDirection.AFTERNOON, null);

        assertThat(create(twoHours, vehicle(), driver, date, LocalTime.of(23, 0)).getStatusCode())
                .isEqualTo(HttpStatus.OK);
        // Aralık 23:00–23:59 (01:00'a sarmaz). Sarsaydı 23:30–00:30 ile çakışma görülmezdi.
        ResponseEntity<ApiError> late = createExpectingError(empty, vehicle(), driver, date, LocalTime.of(23, 30));
        assertThat(late.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(late.getBody().message()).contains("(23:00–23:59)");
        // Aynı günün gece yarısı sonrası saati (00:30–01:30) 23:00 seferiyle çakışmaz.
        assertThat(create(empty, vehicle(), driver, date, LocalTime.of(0, 30)).getStatusCode())
                .isEqualTo(HttpStatus.OK);
    }

    @Test
    void withoutPlannedStart_windowIsRouteMinToMax_asBefore() {
        LocalDate date = LocalDate.of(2027, 3, 5);
        Vehicle vehicle = vehicle();
        Route early = timedRoute(RouteDirection.MORNING, null, LocalTime.of(7, 0), LocalTime.of(7, 40));
        Route later = timedRoute(RouteDirection.MORNING, LocalTime.of(8, 30), LocalTime.of(8, 0));
        Route empty = timedRoute(RouteDirection.MORNING, null);

        // Planlanan çıkışsız sefer: 07:00–07:40.
        assertThat(create(early, vehicle, driver(), date, null).getStatusCode()).isEqualTo(HttpStatus.OK);
        // Aynı yön ama saatleri çakışmayan çıkışsız sefer (08:00–08:30): kabul (yön değil saat belirleyici).
        assertThat(create(later, vehicle, driver(), date, null).getStatusCode()).isEqualTo(HttpStatus.OK);
        // 06:50 çıkışlı 60 dk sefer (06:50–07:50) yalnız 07:00–07:40 ile çakışır.
        ResponseEntity<ApiError> clash = createExpectingError(empty, vehicle, driver(), date, LocalTime.of(6, 50));
        assertThat(clash.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(clash.getBody().message()).contains("(07:00–07:40)");
        // 08:31 sonrası serbest.
        assertThat(create(empty, vehicle, driver(), date, LocalTime.of(8, 31)).getStatusCode())
                .isEqualTo(HttpStatus.OK);
    }

    @Test
    void whenAWindowCannotBeComputed_sameDirectionRuleApplies() {
        LocalDate date = LocalDate.of(2027, 3, 8);
        Driver driver = driver();
        Route noTimesMorning = timedRoute(RouteDirection.MORNING, null);
        Route noTimesAfternoon = timedRoute(RouteDirection.AFTERNOON, null);

        // Ne durak/hedef saati ne planlanan çıkış → aralık yok.
        assertThat(create(noTimesMorning, vehicle(), driver, date, null).getStatusCode()).isEqualTo(HttpStatus.OK);
        // Aynı yön (saati ne olursa olsun): 409, "aynı yönde" mesajı.
        ResponseEntity<ApiError> sameDirection =
                createExpectingError(noTimesMorning, vehicle(), driver, date, LocalTime.of(15, 0));
        assertThat(sameDirection.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(sameDirection.getBody().message())
                .isEqualTo("Bu şoför, bu tarihte aynı yönde başka bir sefere atanmış.");
        // Farklı yön: serbest.
        assertThat(create(noTimesAfternoon, vehicle(), driver, date, LocalTime.of(7, 0)).getStatusCode())
                .isEqualTo(HttpStatus.OK);
    }

    @Test
    void update_movingPlannedTime_usesNewWindow() {
        LocalDate date = LocalDate.of(2027, 3, 9);
        Driver driver = driver();
        Route route = timedRoute(RouteDirection.MORNING, LocalTime.of(7, 30), LocalTime.of(7, 0));
        assertThat(create(route, vehicle(), driver, date, LocalTime.of(16, 0)).getStatusCode())
                .isEqualTo(HttpStatus.OK); // 16:00–16:30
        ResponseEntity<TripResponse> second = restTemplate().exchange("/api/trips", HttpMethod.POST,
                new HttpEntity<>(new TripCreateRequest(route.getId(), vehicle().getId(), driver.getId(), null, date,
                        RouteDirection.MORNING, LocalTime.of(7, 0)), auth(admin())), TripResponse.class);
        assertThat(second.getStatusCode()).isEqualTo(HttpStatus.OK);

        String url = "/api/trips/" + second.getBody().id();
        // 07:00 → 16:15: 16:15–16:45, 16:00–16:30 ile çakışır.
        assertThat(restTemplate().exchange(url, HttpMethod.PATCH, new HttpEntity<>(
                new TripUpdateRequest(LocalTime.of(16, 15), null, null, null, null), auth(admin())), ApiError.class)
                .getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        // 07:00 → 16:31: çakışmaz.
        ResponseEntity<TripResponse> moved = restTemplate().exchange(url, HttpMethod.PATCH, new HttpEntity<>(
                new TripUpdateRequest(LocalTime.of(16, 31), null, null, null, null), auth(admin())), TripResponse.class);
        assertThat(moved.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(moved.getBody().plannedStartTime()).isEqualTo(LocalTime.of(16, 31));
    }
}
