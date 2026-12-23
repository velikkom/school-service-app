package com.okulservisi.backend.serviceplan;

import static org.assertj.core.api.Assertions.assertThat;

import com.okulservisi.backend.route.entity.Route;
import com.okulservisi.backend.route.entity.RouteDirection;
import com.okulservisi.backend.user.entity.Role;
import com.okulservisi.backend.user.entity.User;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import tools.jackson.databind.JsonNode;

/**
 * docs/API.md §33 "Plan", "Plan güncelleme etkisi", {@code DELETE}, {@code POST /{id}/trips} ve RBAC (yalnız ADMIN).
 * Gerçek PostgreSQL (Testcontainers), HTTP uçları üzerinden; "bugün" ayarlanabilir test saatinden (2091+).
 */
class ServicePlanApiTest extends AbstractServicePlanTest {

    // ------------------------------------------------------------------ oluşturma

    @Test
    void create_generatesHorizonWeekdays_notifiesStaff_withoutTripCreatedNotifications() {
        LocalDate today = newToday();
        Route route = namedRoute("Buca", RouteDirection.MORNING, null);
        Crew crew = crew();

        JsonNode plan = createPlan(planBody(route, crew, "07:00", List.of("FRIDAY", "MONDAY", "WEDNESDAY",
                "TUESDAY", "THURSDAY"), today, today.plusDays(60)));
        long planId = plan.get("id").asLong();
        assertThat(plan.get("routeId").asLong()).isEqualTo(route.getId());
        assertThat(plan.get("routeName").asString()).isEqualTo(route.getName());
        assertThat(plan.get("direction").asString()).isEqualTo("MORNING");
        assertThat(plan.get("vehiclePlate").asString()).isEqualTo(crew.vehicle.getPlate());
        assertThat(plan.get("driverId").asLong()).isEqualTo(crew.driver.getId());
        assertThat(plan.get("hostessId").asLong()).isEqualTo(crew.hostess.getId());
        assertThat(plan.get("plannedStartTime").asString()).startsWith("07:00");
        List<String> weekdays = new ArrayList<>();
        plan.get("weekdays").forEach(n -> weekdays.add(n.asString()));
        assertThat(weekdays).as("Pazartesi → Pazar sırası").containsExactlyElementsOf(MON_FRI);
        assertThat(plan.get("validFrom").asString()).isEqualTo(today.toString());
        assertThat(plan.get("validTo").asString()).isEqualTo(today.plusDays(60).toString());
        assertThat(plan.get("version").isNull()).isFalse();

        // Ufuk: bugün + 13 gün → 10 hafta içi günü.
        List<Map<String, Object>> trips = planTrips(planId);
        assertThat(dates(trips)).containsExactlyElementsOf(weekdaysBetween(today, today.plusDays(13)));
        for (Map<String, Object> t : trips) {
            assertThat(t.get("status")).isEqualTo("PLANNED");
            assertThat(t.get("manually_modified")).isEqualTo(false);
            assertThat(((Number) t.get("driver_id")).longValue()).isEqualTo(crew.driver.getId());
            assertThat(((Number) t.get("hostess_id")).longValue()).isEqualTo(crew.hostess.getId());
            assertThat(t.get("planned_start_time").toString()).startsWith("07:00");
            // §33: üretilen seferler için §28 "Sefer oluşturuldu" bildirimi YOK.
            assertThat(countLikeAll("trip:" + idOf(t) + ":created:%")).isZero();
        }

        int version = plan.get("version").asInt();
        User driverUser = crew.driver.getUser();
        User hostessUser = crew.hostess.getUser();
        assertThat(count(driverUser, "service-plan:" + planId + ":v" + version + ":staff:" + driverUser.getId()))
                .isEqualTo(1);
        assertThat(count(hostessUser, "service-plan:" + planId + ":v" + version + ":staff:" + hostessUser.getId()))
                .isEqualTo(1);

        // GET tekil + liste (routeId / activeOn süzgeci).
        JsonNode got = json(call(admin(), HttpMethod.GET, PLANS + "/" + planId, null), HttpStatus.OK);
        assertThat(got.get("id").asLong()).isEqualTo(planId);
        JsonNode list = json(call(admin(), HttpMethod.GET, PLANS + "?routeId=" + route.getId(), null), HttpStatus.OK);
        assertThat(list.size()).isEqualTo(1);
        JsonNode notActive = json(call(admin(), HttpMethod.GET,
                PLANS + "?routeId=" + route.getId() + "&activeOn=" + today.plusDays(61), null), HttpStatus.OK);
        assertThat(notActive.size()).isZero();
        assertThat(status(admin(), HttpMethod.GET, PLANS + "/999999999", null)).isEqualTo(404);
    }

    @Test
    void create_validation() {
        LocalDate today = newToday();
        Route route = namedRoute("Doğrulama", RouteDirection.MORNING, null);
        Crew crew = crew();
        LocalDate to = today.plusDays(30);

        // validTo < validFrom
        assertThat(status(admin(), HttpMethod.POST, PLANS, planBody(route, crew, "07:00", MON_FRI, today,
                today.minusDays(1)))).isEqualTo(400);
        // boş weekdays
        assertThat(status(admin(), HttpMethod.POST, PLANS, planBody(route, crew, "07:00", List.of(), today, to)))
                .isEqualTo(400);

        // pasif güzergâh / araç / şoför / hostes → 400
        Route inactiveRoute = namedRoute("Pasif", RouteDirection.MORNING, null);
        inactiveRoute.setActive(false);
        routeRepository.save(inactiveRoute);
        assertThat(status(admin(), HttpMethod.POST, PLANS, planBody(inactiveRoute, crew, "07:00", MON_FRI, today, to)))
                .isEqualTo(400);
        assertInactive400(route, today, to, c -> {
            c.vehicle.setActive(false);
            vehicleRepository.save(c.vehicle);
        });
        assertInactive400(route, today, to, c -> {
            c.driver.setActive(false);
            driverRepository.save(c.driver);
        });
        assertInactive400(route, today, to, c -> {
            c.hostess.setActive(false);
            hostessRepository.save(c.hostess);
        });
    }

    private void assertInactive400(Route route, LocalDate from, LocalDate to, Consumer<Crew> deactivate) {
        Crew c = crew();
        deactivate.accept(c);
        assertThat(status(admin(), HttpMethod.POST, PLANS, planBody(route, c, "07:00", MON_FRI, from, to)))
                .isEqualTo(400);
        assertThat(json(call(admin(), HttpMethod.GET, PLANS + "?routeId=" + route.getId(), null), HttpStatus.OK)
                .size()).isZero();
    }

    @Test
    void create_overlapRules() {
        LocalDate today = newToday();
        Route route = namedRoute("Kesişme", RouteDirection.MORNING, null);
        Crew crewA = crew();
        createPlan(planBody(route, crewA, "07:00", List.of("MONDAY", "TUESDAY", "WEDNESDAY"), today,
                today.plusDays(30)));

        // Aynı güzergâh, kesişen tarih + gün → 409.
        assertThat(status(admin(), HttpMethod.POST, PLANS, planBody(route, crew(), "07:00",
                List.of("WEDNESDAY", "THURSDAY"), today.plusDays(10), today.plusDays(40)))).isEqualTo(409);
        // Aynı güzergâh, ayrık günler → izinli.
        createPlan(planBody(route, crew(), "07:00", List.of("THURSDAY", "FRIDAY"), today, today.plusDays(30)));
        // Aynı güzergâh, ayrık tarih aralığı → izinli.
        createPlan(planBody(route, crew(), "07:00", List.of("MONDAY"), today.plusDays(31), today.plusDays(50)));

        // Aynı şoför, başka güzergâh, kesişen tarih + gün + saat → 409 (mesajda çakışan güzergâh adı).
        Route other = namedRoute("Diğer", RouteDirection.MORNING, null);
        Crew sameDriver = crew();
        sameDriver.driver = crewA.driver;
        ResponseEntity<String> clash = call(admin(), HttpMethod.POST, PLANS, planBody(other, sameDriver, "07:30",
                List.of("TUESDAY"), today, today.plusDays(20)));
        assertThat(clash.getStatusCode().value()).isEqualTo(409);
        assertThat(clash.getBody()).contains(route.getName());
        // Aynı araç → 409.
        Crew sameVehicle = crew();
        sameVehicle.vehicle = crewA.vehicle;
        assertThat(status(admin(), HttpMethod.POST, PLANS, planBody(other, sameVehicle, "07:00",
                List.of("MONDAY"), today, today.plusDays(20)))).isEqualTo(409);
        // Aynı şoför ama saat aralığı ayrık (07:00–08:00 vs 15:00–16:00) → izinli.
        createPlan(planBody(other, sameDriver, "15:00", List.of("TUESDAY"), today, today.plusDays(20)));
        // Aynı hostes, ayrık günler → izinli.
        Route third = namedRoute("Üçüncü", RouteDirection.MORNING, null);
        Crew sameHostess = crew();
        sameHostess.hostess = crewA.hostess;
        createPlan(planBody(third, sameHostess, "07:00", List.of("SATURDAY"), today, today.plusDays(20)));
    }

    // ------------------------------------------------------------------ güncelleme

    @Test
    void patch_rejections() {
        LocalDate today = newToday();
        Route route = namedRoute("Patch", RouteDirection.MORNING, null);
        Crew crew = crew();
        long planId = createPlan(planBody(route, crew, "07:00", MON_FRI, today, today.plusDays(30))).get("id")
                .asLong();
        Route other = namedRoute("Başka", RouteDirection.MORNING, null);

        assertThat(status(admin(), HttpMethod.PATCH, PLANS + "/" + planId, map("routeId", other.getId())))
                .isEqualTo(400);
        assertThat(status(admin(), HttpMethod.PATCH, PLANS + "/" + planId, map("validTo",
                today.minusDays(1).toString()))).isEqualTo(400);
        assertThat(status(admin(), HttpMethod.PATCH, PLANS + "/" + planId, map("removeHostess", true,
                "hostessId", crew.hostess.getId()))).isEqualTo(400);
        assertThat(status(admin(), HttpMethod.PATCH, PLANS + "/" + planId, map("weekdays", List.of())))
                .isEqualTo(400);
        Crew inactive = crew();
        inactive.driver.setActive(false);
        driverRepository.save(inactive.driver);
        assertThat(status(admin(), HttpMethod.PATCH, PLANS + "/" + planId, map("driverId", inactive.driver.getId())))
                .isEqualTo(400);
        assertThat(status(admin(), HttpMethod.PATCH, PLANS + "/999999999", map("driverId", crew.driver.getId())))
                .isEqualTo(404);

        // Aynı routeId (değişmeyen) + değişiklik yok → 200, sayılar 0.
        JsonNode same = json(call(admin(), HttpMethod.PATCH, PLANS + "/" + planId, map("routeId", route.getId())),
                HttpStatus.OK);
        assertThat(same.get("updatedTrips").asInt()).isZero();
        assertThat(same.get("createdTrips").asInt()).isZero();
        assertThat(same.get("removedTrips").asInt()).isZero();

        // Başka plana konmuş şoföre geçmek (kesişen gün/saat) → 409.
        Route busyRoute = namedRoute("Meşgul", RouteDirection.MORNING, null);
        Crew busy = crew();
        createPlan(planBody(busyRoute, busy, "07:00", List.of("MONDAY"), today, today.plusDays(30)));
        assertThat(status(admin(), HttpMethod.PATCH, PLANS + "/" + planId, map("driverId", busy.driver.getId())))
                .isEqualTo(409);
    }

    @Test
    void patchCrew_updatesUnmodifiedFutureTrips_keepsManualAndPast_notifiesStaffAndPassengers() {
        LocalDate today = newToday();
        Route route = namedRoute("Mürettebat", RouteDirection.MORNING, null);
        Family family = family(route, today.minusDays(30));
        Crew crew = crew();
        JsonNode plan = createPlan(planBody(route, crew, "07:00", MON_FRI, today, today.plusDays(60)));
        long planId = plan.get("id").asLong();
        int version = plan.get("version").asInt();

        // Bir günü elle değiştir (T+7): manuallyModified=true.
        LocalDate manualDay = today.plusDays(7);
        long manualTripId = planTrips(planId).stream().filter(r -> dateOf(r).equals(manualDay)).findFirst()
                .map(AbstractServicePlanTest::idOf).orElseThrow();
        Crew spare = crew();
        JsonNode patchedTrip = json(call(admin(), HttpMethod.PATCH, "/api/trips/" + manualTripId,
                map("driverId", spare.driver.getId())), HttpStatus.OK);
        assertThat(patchedTrip.get("manuallyModified").asBoolean()).isTrue();
        assertThat(patchedTrip.get("servicePlanId").asLong()).isEqualTo(planId);

        // Saat iki gün ilerler (Çarşamba): T ve T+1 artık geçmiş.
        LocalDate now = today.plusDays(2);
        setToday(now);
        Crew next = crew();
        JsonNode result = json(call(admin(), HttpMethod.PATCH, PLANS + "/" + planId,
                map("driverId", next.driver.getId())), HttpStatus.OK);
        // T+2..T+13 hafta içi = 8; elle değiştirilen 1 hariç → 7. Ufuk T+2..T+15 → yeni 2 gün (T+14, T+15).
        assertThat(result.get("updatedTrips").asInt()).isEqualTo(7);
        assertThat(result.get("removedTrips").asInt()).isZero();
        assertThat(result.get("createdTrips").asInt()).isEqualTo(2);
        assertThat(result.get("skipped").size()).isZero();
        assertThat(result.get("plan").get("driverId").asLong()).isEqualTo(next.driver.getId());

        for (Map<String, Object> t : planTrips(planId)) {
            LocalDate d = dateOf(t);
            long driverId = ((Number) t.get("driver_id")).longValue();
            if (d.isBefore(now)) {
                assertThat(driverId).as("geçmiş gün değişmez: " + d).isEqualTo(crew.driver.getId());
            } else if (d.equals(manualDay)) {
                assertThat(driverId).as("elle değiştirilen gün korunur").isEqualTo(spare.driver.getId());
                assertThat(t.get("manually_modified")).isEqualTo(true);
            } else {
                assertThat(driverId).as("gün " + d).isEqualTo(next.driver.getId());
                assertThat(t.get("manually_modified")).isEqualTo(false);
            }
        }

        // Bildirimler: anahtar değişiklik ÖNCESİ sürüm; çıkarılan + eklenen + kalan personel; yolcular + veliler.
        String prefix = "service-plan:" + planId + ":v" + version + ":";
        User oldDriver = crew.driver.getUser();
        User newDriver = next.driver.getUser();
        User hostessUser = crew.hostess.getUser();
        assertThat(count(oldDriver, prefix + oldDriver.getId())).isEqualTo(1);
        assertThat(bodies(oldDriver, prefix + oldDriver.getId()).get(0)).contains("göreviniz yok");
        assertThat(count(newDriver, prefix + newDriver.getId())).isEqualTo(1);
        assertThat(count(hostessUser, prefix + hostessUser.getId())).isEqualTo(1);
        assertThat(bodies(hostessUser, prefix + hostessUser.getId()).get(0)).contains("şoför");
        assertThat(count(family.parentUser, prefix + family.parentUser.getId())).isEqualTo(1);
        assertThat(count(family.studentUser, prefix + family.studentUser.getId())).isEqualTo(1);
    }

    @Test
    void patchWeekdays_removesAndCreatesTrips_staffNotifiedButNotPassengers() {
        LocalDate today = newToday();
        Route route = namedRoute("Günler", RouteDirection.MORNING, null);
        Family family = family(route, today.minusDays(30));
        Crew crew = crew();
        JsonNode plan = createPlan(planBody(route, crew, "07:00", MON_FRI, today, today.plusDays(60)));
        long planId = plan.get("id").asLong();
        int version = plan.get("version").asInt();

        JsonNode result = json(call(admin(), HttpMethod.PATCH, PLANS + "/" + planId,
                map("weekdays", List.of("MONDAY", "WEDNESDAY", "FRIDAY", "SATURDAY"))), HttpStatus.OK);
        // Kaldırılan: Salı + Perşembe (2 hafta) = 4; eklenen: Cumartesi T+5, T+12 = 2.
        assertThat(result.get("removedTrips").asInt()).isEqualTo(4);
        assertThat(result.get("createdTrips").asInt()).isEqualTo(2);
        assertThat(result.get("updatedTrips").asInt()).isZero();
        assertThat(dates(planTrips(planId))).containsExactly(today, today.plusDays(2), today.plusDays(4),
                today.plusDays(5), today.plusDays(7), today.plusDays(9), today.plusDays(11), today.plusDays(12));

        String prefix = "service-plan:" + planId + ":v" + version + ":";
        User driverUser = crew.driver.getUser();
        assertThat(count(driverUser, prefix + driverUser.getId())).isEqualTo(1);
        assertThat(bodies(driverUser, prefix + driverUser.getId()).get(0)).contains("günler");
        // Yalnız gün değişikliği → yolculara gitmez.
        assertThat(count(family.parentUser, prefix + family.parentUser.getId())).isZero();
        assertThat(count(family.studentUser, prefix + family.studentUser.getId())).isZero();
    }

    // ------------------------------------------------------------------ silme

    @Test
    void delete_futurePlan_isDeleted_tripsRemoved_staffNotified() {
        LocalDate today = newToday();
        Route route = namedRoute("Gelecek", RouteDirection.MORNING, null);
        Crew crew = crew();
        JsonNode plan = createPlan(planBody(route, crew, "07:00", MON_FRI, today.plusDays(3), today.plusDays(40)));
        long planId = plan.get("id").asLong();
        int version = plan.get("version").asInt();
        assertThat(planTrips(planId)).isNotEmpty();

        assertThat(status(admin(), HttpMethod.DELETE, PLANS + "/" + planId, null)).isEqualTo(204);
        assertThat(status(admin(), HttpMethod.GET, PLANS + "/" + planId, null)).isEqualTo(404);
        assertThat(routeTrips(route.getId())).isEmpty();
        User driverUser = crew.driver.getUser();
        String key = "service-plan:" + planId + ":v" + version + ":" + driverUser.getId();
        assertThat(count(driverUser, key)).isEqualTo(1);
        assertThat(bodies(driverUser, key).get(0)).contains("sona erdi");
        assertThat(status(admin(), HttpMethod.DELETE, PLANS + "/" + planId, null)).isEqualTo(404);
    }

    @Test
    void delete_planStartingToday_isDeleted() {
        LocalDate today = newToday();
        Route route = namedRoute("Bugün", RouteDirection.MORNING, null);
        long planId = createPlan(planBody(route, crew(), "07:00", MON_FRI, today, today.plusDays(40))).get("id")
                .asLong();
        assertThat(status(admin(), HttpMethod.DELETE, PLANS + "/" + planId, null)).isEqualTo(204);
        assertThat(status(admin(), HttpMethod.GET, PLANS + "/" + planId, null)).isEqualTo(404);
        assertThat(routeTrips(route.getId())).isEmpty();
    }

    @Test
    void delete_runningPlan_setsValidToYesterday_keepsPastAndManual_cancelsTripsWithDependents() {
        LocalDate today = newToday();
        Route route = namedRoute("Süren", RouteDirection.MORNING, null);
        Crew crew = crew();
        long planId = createPlan(planBody(route, crew, "07:00", MON_FRI, today, today.plusDays(60))).get("id")
                .asLong();
        List<Map<String, Object>> before = planTrips(planId);
        long withIncident = before.stream().filter(r -> dateOf(r).equals(today.plusDays(3))).findFirst()
                .map(AbstractServicePlanTest::idOf).orElseThrow();
        addIncident(withIncident);
        long manual = before.stream().filter(r -> dateOf(r).equals(today.plusDays(4))).findFirst()
                .map(AbstractServicePlanTest::idOf).orElseThrow();
        json(call(admin(), HttpMethod.PATCH, "/api/trips/" + manual, map("plannedStartTime", "07:15")),
                HttpStatus.OK);

        LocalDate now = today.plusDays(2);
        setToday(now);
        assertThat(status(admin(), HttpMethod.DELETE, PLANS + "/" + planId, null)).isEqualTo(204);

        JsonNode plan = json(call(admin(), HttpMethod.GET, PLANS + "/" + planId, null), HttpStatus.OK);
        assertThat(plan.get("validTo").asString()).isEqualTo(now.minusDays(1).toString());

        List<Map<String, Object>> after = planTrips(planId);
        assertThat(dates(after)).containsExactly(today, today.plusDays(1), today.plusDays(3), today.plusDays(4));
        for (Map<String, Object> t : after) {
            LocalDate d = dateOf(t);
            if (d.equals(today.plusDays(3))) {
                assertThat(t.get("status")).isEqualTo("CANCELLED");
                assertThat(t.get("cancellation_reason")).isEqualTo("Servis planı değişti");
            } else {
                assertThat(t.get("status")).as("gün " + d).isEqualTo("PLANNED");
            }
        }
        // §21 sefer başına iptal bildirimi bu yolla gitmez.
        assertThat(countLikeAll("trip:" + withIncident + ":cancelled")).isZero();

        // Bitmiş plan için generate yeni sefer üretmez.
        assertThat(generator.run(now).created()).isZero();
        assertThat(planTrips(planId)).hasSize(4);
    }

    // ------------------------------------------------------------------ tek gün oluşturma

    @Test
    void createTripForDay_rules() {
        LocalDate today = newToday();
        Route route = namedRoute("TekGün", RouteDirection.MORNING, null);
        Crew crew = crew();
        long planId = createPlan(planBody(route, crew, "07:00", MON_FRI, today, today.plusDays(60))).get("id")
                .asLong();
        String url = PLANS + "/" + planId + "/trips";

        assertThat(status(admin(), HttpMethod.POST, url, map("date", today.minusDays(1).toString()))).isEqualTo(400);
        assertThat(status(admin(), HttpMethod.POST, url, map("date", today.plusDays(5).toString())))
                .as("Cumartesi: plan öngörmüyor").isEqualTo(400);
        assertThat(status(admin(), HttpMethod.POST, url, map("date", today.plusDays(61).toString())))
                .as("validTo sonrası").isEqualTo(400);
        assertThat(status(admin(), HttpMethod.POST, url, map())).isEqualTo(400);
        assertThat(status(admin(), HttpMethod.POST, url, map("date", today.plusDays(3).toString())))
                .as("ufuk içinde zaten var").isEqualTo(409);
        assertThat(status(admin(), HttpMethod.POST, PLANS + "/999999999/trips",
                map("date", today.plusDays(22).toString()))).isEqualTo(404);

        LocalDate outside = today.plusDays(22); // Salı, ufuk dışı
        JsonNode trip = json(call(admin(), HttpMethod.POST, url, map("date", outside.toString())), HttpStatus.CREATED);
        assertThat(trip.get("servicePlanId").asLong()).isEqualTo(planId);
        assertThat(trip.get("manuallyModified").asBoolean()).isFalse();
        assertThat(trip.get("businessDate").asString()).isEqualTo(outside.toString());
        assertThat(trip.get("driverId").asLong()).isEqualTo(crew.driver.getId());
        assertThat(trip.get("status").asString()).isEqualTo("PLANNED");
        // Tek, açık istek: §28 "Sefer oluşturuldu" gider.
        User driverUser = crew.driver.getUser();
        assertThat(count(driverUser, "trip:" + trip.get("id").asLong() + ":created:" + driverUser.getId()))
                .isEqualTo(1);
        assertThat(status(admin(), HttpMethod.POST, url, map("date", outside.toString()))).isEqualTo(409);

        LocalDate holiday = today.plusDays(23);
        addHoliday(holiday, null, "Test tatili");
        assertThat(status(admin(), HttpMethod.POST, url, map("date", holiday.toString()))).isEqualTo(409);

        route.setActive(false);
        routeRepository.save(route);
        assertThat(status(admin(), HttpMethod.POST, url, map("date", today.plusDays(24).toString())))
                .as("pasif güzergâh").isEqualTo(400);
    }

    @Test
    void createTripForDay_inactivePlanVehicle_400WithGeneratorReason() {
        LocalDate today = newToday();
        Route route = namedRoute("PasifAraç", RouteDirection.MORNING, null);
        Crew crew = crew();
        long planId = createPlan(planBody(route, crew, "07:00", MON_FRI, today, today.plusDays(60))).get("id")
                .asLong();
        crew.vehicle.setActive(false);
        vehicleRepository.save(crew.vehicle);

        LocalDate outside = today.plusDays(22); // Salı, ufuk dışı
        ResponseEntity<String> response = call(admin(), HttpMethod.POST, PLANS + "/" + planId + "/trips",
                map("date", outside.toString()));
        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(response.getBody()).contains("Planın aracı pasif.");
        assertThat(dates(planTrips(planId))).doesNotContain(outside);
    }

    // ------------------------------------------------------------------ RBAC

    @Test
    void rbac_nonAdminForbidden_unauthenticated401() {
        LocalDate today = newToday();
        Route route = namedRoute("RBAC", RouteDirection.MORNING, null);
        Crew crew = crew();
        long planId = createPlan(planBody(route, crew, "07:00", MON_FRI, today, today.plusDays(30))).get("id")
                .asLong();
        long tripId = idOf(planTrips(planId).get(0));
        long holidayId = addHoliday(today.plusDays(25), null, "RBAC tatili").get("created").get(0).get("id").asLong();
        String month = today.toString().substring(0, 7);

        record Req(HttpMethod method, String url, Object body) {
        }
        List<Req> requests = List.of(
                new Req(HttpMethod.GET, PLANS, null),
                new Req(HttpMethod.GET, PLANS + "/calendar?month=" + month, null),
                new Req(HttpMethod.GET, PLANS + "/" + planId, null),
                new Req(HttpMethod.POST, PLANS, planBody(namedRoute("RBAC2", RouteDirection.MORNING, null), crew(),
                        "07:00", MON_FRI, today, today.plusDays(10))),
                new Req(HttpMethod.PATCH, PLANS + "/" + planId, map("plannedStartTime", "07:30")),
                new Req(HttpMethod.DELETE, PLANS + "/" + planId, null),
                new Req(HttpMethod.POST, PLANS + "/generate", null),
                new Req(HttpMethod.POST, PLANS + "/" + planId + "/trips", map("date", today.plusDays(22).toString())),
                new Req(HttpMethod.GET, HOLIDAYS + "?year=" + today.getYear(), null),
                new Req(HttpMethod.POST, HOLIDAYS, map("from", today.plusDays(26).toString(), "name", "X")),
                new Req(HttpMethod.DELETE, HOLIDAYS + "/" + holidayId, null),
                new Req(HttpMethod.POST, "/api/trips/bulk-update", map("tripIds", List.of(tripId),
                        "plannedStartTime", "07:45")),
                new Req(HttpMethod.POST, "/api/trips/bulk-cancel", map("tripIds", List.of(tripId))));

        for (Role role : List.of(Role.DRIVER, Role.HOSTESS, Role.PARENT, Role.STUDENT)) {
            User u = role == Role.DRIVER ? crew.driver.getUser() : role == Role.HOSTESS ? crew.hostess.getUser()
                    : user(role);
            for (Req r : requests) {
                assertThat(status(u, r.method(), r.url(), r.body())).as(role + " " + r.method() + " " + r.url())
                        .isEqualTo(403);
            }
        }
        for (Req r : requests) {
            assertThat(status(null, r.method(), r.url(), r.body())).as("anonim " + r.method() + " " + r.url())
                    .isEqualTo(401);
        }
        // Hiçbir şey değişmedi.
        assertThat(status(admin(), HttpMethod.GET, PLANS + "/" + planId, null)).isEqualTo(200);
        assertThat(planTrips(planId)).allSatisfy(t -> assertThat(t.get("status")).isEqualTo("PLANNED"));
    }
}
