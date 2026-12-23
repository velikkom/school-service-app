package com.okulservisi.backend.serviceplan;

import static org.assertj.core.api.Assertions.assertThat;

import com.okulservisi.backend.route.entity.Route;
import com.okulservisi.backend.route.entity.RouteDirection;
import com.okulservisi.backend.user.entity.User;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.LongStream;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import tools.jackson.databind.JsonNode;

/**
 * docs/API.md §33 "Günlük değişiklik": tek gün ({@code PATCH /api/trips/{id}} → {@code manuallyModified}, yolculara
 * bildirim) ve toplu değişiklik / toplu iptal (kısmi başarı, tekrarsız id, istek başı kişi başı TEK özet).
 */
class TripDailyChangeTest extends AbstractServicePlanTest {

    private Map<LocalDate, Long> tripsByDate(long planId) {
        Map<LocalDate, Long> out = new HashMap<>();
        planTrips(planId).forEach(r -> out.put(dateOf(r), idOf(r)));
        return out;
    }

    private Map<String, Object> tripRow(long tripId) {
        return jdbc.queryForMap("SELECT id, status, driver_id, vehicle_id, manually_modified, cancellation_reason "
                + "FROM trip WHERE id = ?", tripId);
    }

    private int tripVersion(long tripId) {
        return json(call(admin(), HttpMethod.GET, "/api/trips/" + tripId, null), HttpStatus.OK).get("version").asInt();
    }

    // ------------------------------------------------------------------ tek gün

    @Test
    void tripPatch_setsManuallyModifiedOnlyOnRealChange_notifiesPassengersOnCrewChange() {
        LocalDate today = newToday();
        Route route = namedRoute("TekGünDeğişiklik", RouteDirection.MORNING, null);
        Family family = family(route, today.minusDays(30));
        Crew crew = crew();
        long planId = createPlan(planBody(route, crew, "07:00", MON_FRI, today, today.plusDays(60))).get("id")
                .asLong();
        Map<LocalDate, Long> trips = tripsByDate(planId);
        long tripId = trips.get(today.plusDays(1));

        // Aynı değerler → gerçek değişiklik yok → manuallyModified false.
        JsonNode same = json(call(admin(), HttpMethod.PATCH, "/api/trips/" + tripId, map("driverId",
                crew.driver.getId(), "vehicleId", crew.vehicle.getId(), "plannedStartTime", "07:00")), HttpStatus.OK);
        assertThat(same.get("manuallyModified").asBoolean()).isFalse();
        assertThat(tripRow(tripId).get("manually_modified")).isEqualTo(false);

        int version = tripVersion(tripId);
        Crew next = crew();
        JsonNode changed = json(call(admin(), HttpMethod.PATCH, "/api/trips/" + tripId, map("vehicleId",
                next.vehicle.getId())), HttpStatus.OK);
        assertThat(changed.get("manuallyModified").asBoolean()).isTrue();
        assertThat(changed.get("servicePlanId").asLong()).isEqualTo(planId);
        String passengersKey = "trip:" + tripId + ":v" + version + ":passengers";
        assertThat(count(family.parentUser, passengersKey)).isEqualTo(1);
        assertThat(count(family.studentUser, passengersKey)).isEqualTo(1);
        assertThat(bodies(family.parentUser, passengersKey).get(0)).contains("araç " + next.vehicle.getPlate());
        assertThat(count(crew.driver.getUser(), passengersKey)).as("personele yolcu mesajı gitmez").isZero();

        // Yalnız saat değişikliği: manuallyModified true; yolcu (araç/şoför/hostes) mesajı yok, §21 saat mesajı var.
        long timeTrip = trips.get(today.plusDays(2));
        int timeVersion = tripVersion(timeTrip);
        JsonNode timeChanged = json(call(admin(), HttpMethod.PATCH, "/api/trips/" + timeTrip,
                map("plannedStartTime", "07:30")), HttpStatus.OK);
        assertThat(timeChanged.get("manuallyModified").asBoolean()).isTrue();
        assertThat(count(family.parentUser, "trip:" + timeTrip + ":v" + timeVersion + ":passengers")).isZero();
        assertThat(count(family.parentUser, "trip:" + timeTrip + ":v" + timeVersion + ":planned-time")).isEqualTo(1);

        // Hostes kaldırma da gerçek değişikliktir.
        long hostessTrip = trips.get(today.plusDays(3));
        int hostessVersion = tripVersion(hostessTrip);
        JsonNode noHostess = json(call(admin(), HttpMethod.PATCH, "/api/trips/" + hostessTrip,
                map("removeHostess", true)), HttpStatus.OK);
        assertThat(noHostess.get("manuallyModified").asBoolean()).isTrue();
        assertThat(bodies(family.parentUser, "trip:" + hostessTrip + ":v" + hostessVersion + ":passengers").get(0))
                .contains("hostes yok");

        // Plansız (elle açılmış) seferde bayrak değişmez.
        Route manualRoute = namedRoute("ElleDeğişiklik", RouteDirection.MORNING, null);
        long manualId = manualTrip(manualRoute, crew(), today.plusDays(1), "07:00").get("id").asLong();
        JsonNode manual = json(call(admin(), HttpMethod.PATCH, "/api/trips/" + manualId, map("driverId",
                crew().driver.getId())), HttpStatus.OK);
        assertThat(manual.get("manuallyModified").asBoolean()).isFalse();
        assertThat(manual.get("servicePlanId").isNull()).isTrue();
    }

    // ------------------------------------------------------------------ toplu değişiklik

    @Test
    void bulkUpdate_partialSuccess_dedupesIds_oneDigestPerRecipient() {
        LocalDate today = newToday();
        Route route = namedRoute("TopluDeğişiklik", RouteDirection.MORNING, null);
        Family family = family(route, today.minusDays(30));
        Crew crew = crew();
        long planId = createPlan(planBody(route, crew, "07:00", MON_FRI, today, today.plusDays(60))).get("id")
                .asLong();
        Map<LocalDate, Long> trips = tripsByDate(planId);
        long a = trips.get(today.plusDays(1));
        long b = trips.get(today.plusDays(2));
        long c = trips.get(today.plusDays(3));
        long d = trips.get(today.plusDays(4));
        jdbc.update("UPDATE trip SET status = 'IN_PROGRESS', started_at = now() WHERE id = ?", d);

        Crew next = crew();
        // c günü yeni şoför başka bir seferde meşgul → çakışma.
        Route busyRoute = namedRoute("Meşgul", RouteDirection.MORNING, null);
        Crew busyCrew = crew();
        busyCrew.driver = next.driver;
        manualTrip(busyRoute, busyCrew, today.plusDays(3), "07:30");

        long missing = 999_999_999L;
        JsonNode response = json(call(admin(), HttpMethod.POST, "/api/trips/bulk-update", map("tripIds",
                List.of(a, a, b, c, d, missing, b), "driverId", next.driver.getId())), HttpStatus.OK);
        List<Long> done = new ArrayList<>();
        response.get("doneTripIds").forEach(n -> done.add(n.asLong()));
        assertThat(done).containsExactly(a, b);
        Map<Long, String> skipped = new HashMap<>();
        List<Long> skippedOrder = new ArrayList<>();
        response.get("skipped").forEach(n -> {
            skipped.put(n.get("tripId").asLong(), n.get("reason").asString());
            skippedOrder.add(n.get("tripId").asLong());
        });
        assertThat(skippedOrder).containsExactly(c, d, missing);
        assertThat(skipped.get(c)).contains("şoför");
        assertThat(skipped.get(d)).contains("PLANNED");
        assertThat(skipped.get(missing)).isNotBlank();

        for (long id : List.of(a, b)) {
            Map<String, Object> row = tripRow(id);
            assertThat(((Number) row.get("driver_id")).longValue()).isEqualTo(next.driver.getId());
            assertThat(row.get("manually_modified")).isEqualTo(true);
            // Sefer başına §21/§33 bildirimleri yazılmaz.
            assertThat(countLikeAll("trip:" + id + ":v%")).isZero();
        }
        assertThat(((Number) tripRow(c).get("driver_id")).longValue()).isEqualTo(crew.driver.getId());
        assertThat(tripRow(c).get("manually_modified")).isEqualTo(false);

        // Kişi başı TEK özet; aynı istek kimliği.
        List<User> recipients = List.of(family.parentUser, family.studentUser, crew.driver.getUser(),
                next.driver.getUser(), crew.hostess.getUser());
        String requestId = null;
        for (User u : recipients) {
            assertThat(countLike(u, "trip-bulk:%")).as("alıcı " + u.getRole() + " " + u.getId()).isEqualTo(1);
            String key = jdbc.queryForObject("SELECT event_key FROM notification WHERE recipient_user_id = ? "
                    + "AND event_key LIKE 'trip-bulk:%'", String.class, u.getId());
            assertThat(key).endsWith(":" + u.getId());
            String rid = key.substring("trip-bulk:".length(), key.lastIndexOf(':'));
            if (requestId == null) {
                requestId = rid;
            }
            assertThat(rid).isEqualTo(requestId);
        }
        String body = bodies(family.parentUser, "trip-bulk:%").get(0);
        assertThat(body).contains(route.getName()).contains("şoför")
                .contains(String.valueOf(today.plusDays(1).getDayOfMonth()))
                .contains(String.valueOf(today.plusDays(2).getDayOfMonth()));

        // Değişiklik yaratmayan toplu istek: başarılı sayılır ama bayrak ve bildirim yok.
        long e = trips.get(today.plusDays(7));
        JsonNode noop = json(call(admin(), HttpMethod.POST, "/api/trips/bulk-update", map("tripIds", List.of(e),
                "driverId", crew.driver.getId())), HttpStatus.OK);
        assertThat(noop.get("doneTripIds").get(0).asLong()).isEqualTo(e);
        assertThat(tripRow(e).get("manually_modified")).isEqualTo(false);
        assertThat(countLike(family.parentUser, "trip-bulk:%")).isEqualTo(1);
    }

    @Test
    void bulkUpdate_validation() {
        LocalDate today = newToday();
        Route route = namedRoute("TopluDoğrulama", RouteDirection.MORNING, null);
        Crew crew = crew();
        long planId = createPlan(planBody(route, crew, "07:00", MON_FRI, today, today.plusDays(30))).get("id")
                .asLong();
        long tripId = idOf(planTrips(planId).get(0));
        String url = "/api/trips/bulk-update";

        assertThat(status(admin(), HttpMethod.POST, url, map("tripIds", List.of(tripId)))).as("alan yok")
                .isEqualTo(400);
        assertThat(status(admin(), HttpMethod.POST, url, map("tripIds", List.of(tripId), "removeHostess", false)))
                .as("removeHostess=false değişiklik sayılmaz").isEqualTo(400);
        assertThat(status(admin(), HttpMethod.POST, url, map("tripIds", List.of(tripId), "removeHostess", true,
                "hostessId", crew.hostess.getId()))).isEqualTo(400);
        assertThat(status(admin(), HttpMethod.POST, url, map("tripIds", List.of(), "plannedStartTime", "07:10")))
                .isEqualTo(400);
        assertThat(status(admin(), HttpMethod.POST, url, map("plannedStartTime", "07:10"))).isEqualTo(400);
        List<Long> tooMany = LongStream.rangeClosed(1, 201).boxed().toList();
        assertThat(status(admin(), HttpMethod.POST, url, map("tripIds", tooMany, "plannedStartTime", "07:10")))
                .isEqualTo(400);
        assertThat(status(admin(), HttpMethod.POST, "/api/trips/bulk-cancel", map("tripIds", List.of())))
                .isEqualTo(400);
        assertThat(status(admin(), HttpMethod.POST, "/api/trips/bulk-cancel", map("tripIds", tooMany)))
                .isEqualTo(400);
        assertThat(status(admin(), HttpMethod.POST, "/api/trips/bulk-cancel", map("tripIds", List.of(tripId),
                "reason", "x".repeat(501)))).isEqualTo(400);
        // Hiçbiri uygulanmadı.
        assertThat(tripRow(tripId).get("manually_modified")).isEqualTo(false);
        assertThat(tripRow(tripId).get("status")).isEqualTo("PLANNED");
    }

    // ------------------------------------------------------------------ toplu iptal

    @Test
    void bulkCancel_partialSuccess_oneDigestPerRecipient_noPerTripNotification() {
        LocalDate today = newToday();
        Route route = namedRoute("TopluİptalHat", RouteDirection.MORNING, null);
        Family family = family(route, today.minusDays(30));
        Crew crew = crew();
        long planId = createPlan(planBody(route, crew, "07:00", MON_FRI, today, today.plusDays(60))).get("id")
                .asLong();
        Map<LocalDate, Long> trips = tripsByDate(planId);
        long f = trips.get(today.plusDays(7));
        long g = trips.get(today.plusDays(8));
        long h = trips.get(today.plusDays(9));
        jdbc.update("UPDATE trip SET status = 'COMPLETED', started_at = now(), completed_at = now() WHERE id = ?", h);

        JsonNode response = json(call(admin(), HttpMethod.POST, "/api/trips/bulk-cancel", map("tripIds",
                List.of(f, g, g, h), "reason", "  Kar yağışı  ")), HttpStatus.OK);
        List<Long> done = new ArrayList<>();
        response.get("doneTripIds").forEach(n -> done.add(n.asLong()));
        assertThat(done).containsExactly(f, g);
        assertThat(response.get("skipped").size()).isEqualTo(1);
        assertThat(response.get("skipped").get(0).get("tripId").asLong()).isEqualTo(h);

        for (long id : List.of(f, g)) {
            Map<String, Object> row = tripRow(id);
            assertThat(row.get("status")).isEqualTo("CANCELLED");
            assertThat(row.get("cancellation_reason")).isEqualTo("Kar yağışı");
            assertThat(countLikeAll("trip:" + id + ":cancelled")).as("§21 sefer başına iptal bildirimi yok").isZero();
        }
        for (User u : List.of(family.parentUser, family.studentUser, crew.driver.getUser(), crew.hostess.getUser())) {
            assertThat(countLike(u, "trip-bulk:%")).as("alıcı " + u.getRole()).isEqualTo(1);
        }
        assertThat(bodies(family.parentUser, "trip-bulk:%").get(0)).contains("iptal").contains("Kar yağışı")
                .contains(String.valueOf(today.plusDays(7).getDayOfMonth()))
                .contains(String.valueOf(today.plusDays(8).getDayOfMonth()));

        // İptal edilen plan günü üretici tarafından yeniden açılmaz.
        assertThat(generator.run(today).created()).isZero();
        assertThat(tripRow(f).get("status")).isEqualTo("CANCELLED");

        // Hiçbiri başarılı değilse bildirim de yok.
        JsonNode allSkipped = json(call(admin(), HttpMethod.POST, "/api/trips/bulk-cancel", map("tripIds",
                List.of(f))), HttpStatus.OK);
        assertThat(allSkipped.get("doneTripIds").size()).isZero();
        assertThat(countLike(family.parentUser, "trip-bulk:%")).isEqualTo(1);
    }
}
