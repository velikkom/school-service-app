package com.okulservisi.backend.serviceplan;

import static org.assertj.core.api.Assertions.assertThat;

import com.okulservisi.backend.route.entity.Route;
import com.okulservisi.backend.route.entity.RouteDirection;
import com.okulservisi.backend.serviceplan.dto.response.SkippedPlanDay;
import com.okulservisi.backend.serviceplan.service.ServicePlanGenerator;
import com.okulservisi.backend.user.entity.User;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import tools.jackson.databind.JsonNode;

/**
 * docs/API.md §33 "Üretim" ({@link ServicePlanGenerator#run(LocalDate)} doğrudan ve {@code POST /generate}),
 * "Tatil takvimi" ve "Aylık takvim". "Bugün" ayarlanabilir test saatinden (2091+, her test kendi penceresinde).
 */
class ServicePlanGenerationTest extends AbstractServicePlanTest {

    private static List<SkippedPlanDay> skippedOf(ServicePlanGenerator.Result result, long planId) {
        return result.skipped().stream().filter(s -> s.planId() == planId).toList();
    }

    // ------------------------------------------------------------------ üretim

    @Test
    void run_fillsHorizon_isIdempotent_andFollowsToday() {
        LocalDate today = newToday();
        Route route = namedRoute("Ufuk", RouteDirection.MORNING, null);
        long planId = createPlan(planBody(route, crew(), "07:00", MON_FRI, today, today.plusDays(60))).get("id")
                .asLong();
        assertThat(dates(planTrips(planId))).containsExactlyElementsOf(weekdaysBetween(today, today.plusDays(13)));

        ServicePlanGenerator.Result again = generator.run(today);
        assertThat(again.created()).isZero();
        assertThat(skippedOf(again, planId)).isEmpty();
        JsonNode viaApi = json(call(admin(), HttpMethod.POST, PLANS + "/generate", null), HttpStatus.OK);
        assertThat(viaApi.get("created").asInt()).isZero();
        assertThat(viaApi.get("skipped").isArray()).isTrue();

        // Bir hafta sonra ufuk T+7..T+20 → yeni 5 hafta içi günü (T+14..T+18); ikinci çalıştırma 0.
        LocalDate later = today.plusDays(7);
        setToday(later);
        assertThat(generator.run(later).created()).isEqualTo(5);
        assertThat(generator.run(later).created()).isZero();
        assertThat(dates(planTrips(planId))).containsExactlyElementsOf(weekdaysBetween(today, today.plusDays(20)));
        assertThat(planTrips(planId)).allSatisfy(t -> {
            assertThat(t.get("status")).isEqualTo("PLANNED");
            assertThat(t.get("manually_modified")).isEqualTo(false);
        });
    }

    @Test
    void run_respectsValidRangeAndInactiveRoute() {
        LocalDate today = newToday();
        Route route = namedRoute("Aralık", RouteDirection.MORNING, null);
        // validFrom geçmişte, validTo ufuk içinde: üretim yalnız bugünden validTo'ya.
        long planId = createPlan(planBody(route, crew(), "07:00", MON_FRI, today.minusDays(20), today.plusDays(8)))
                .get("id").asLong();
        assertThat(dates(planTrips(planId))).containsExactlyElementsOf(weekdaysBetween(today, today.plusDays(8)));

        Route inactive = namedRoute("PasifÜretim", RouteDirection.MORNING, null);
        long inactivePlan = createPlan(planBody(inactive, crew(), "07:00", MON_FRI, today.plusDays(20),
                today.plusDays(40))).get("id").asLong();
        inactive.setActive(false);
        routeRepository.save(inactive);
        setToday(today.plusDays(20));
        generator.run(today.plusDays(20));
        assertThat(planTrips(inactivePlan)).as("pasif güzergâhta üretim yok").isEmpty();
    }

    @Test
    void run_skipsHolidays_andDaysWithManualTrip() {
        LocalDate today = newToday();
        Route route = namedRoute("Tatil", RouteDirection.MORNING, null);
        addHoliday(today.plusDays(2), null, "Bayram");
        JsonNode manual = manualTrip(route, crew(), today.plusDays(1), "07:00");

        long planId = createPlan(planBody(route, crew(), "07:00", MON_FRI, today, today.plusDays(60))).get("id")
                .asLong();
        List<LocalDate> expected = new ArrayList<>(weekdaysBetween(today, today.plusDays(13)));
        expected.remove(today.plusDays(1));
        expected.remove(today.plusDays(2));
        assertThat(dates(planTrips(planId))).containsExactlyElementsOf(expected);

        ServicePlanGenerator.Result again = generator.run(today);
        assertThat(again.created()).isZero();
        assertThat(skippedOf(again, planId)).as("elle açılmış sefer olan gün atlandı sayılmaz").isEmpty();

        // Elle açılan sefer iptal edilince o gün plandan üretilir.
        json(call(admin(), HttpMethod.POST, "/api/trips/bulk-cancel", map("tripIds", List.of(manual.get("id")
                .asLong()))), HttpStatus.OK);
        assertThat(generator.run(today).created()).isEqualTo(1);
        assertThat(dates(planTrips(planId))).contains(today.plusDays(1)).doesNotContain(today.plusDays(2));
    }

    @Test
    void run_crewConflictSkipped_adminNotifiedOnce_inactiveResourceSkipped() {
        LocalDate today = newToday();
        Crew crew = crew();
        Route other = namedRoute("Diğer", RouteDirection.MORNING, null);
        Crew otherCrew = crew();
        otherCrew.driver = crew.driver;
        LocalDate busyDay = today.plusDays(2);
        manualTrip(other, otherCrew, busyDay, "07:30");

        Route route = namedRoute("Çakışma", RouteDirection.MORNING, null);
        User admin = admin();
        long planId = createPlan(planBody(route, crew, "07:00", MON_FRI, today, today.plusDays(60))).get("id")
                .asLong();
        List<LocalDate> expected = new ArrayList<>(weekdaysBetween(today, today.plusDays(13)));
        expected.remove(busyDay);
        assertThat(dates(planTrips(planId))).containsExactlyElementsOf(expected);

        ServicePlanGenerator.Result result = generator.run(today);
        assertThat(result.created()).isZero();
        List<SkippedPlanDay> skipped = skippedOf(result, planId);
        assertThat(skipped).hasSize(1);
        assertThat(skipped.get(0).date()).isEqualTo(busyDay);
        assertThat(skipped.get(0).routeName()).isEqualTo(route.getName());
        assertThat(skipped.get(0).reason()).contains("şoför");
        generator.run(today);
        String key = "service-plan:" + planId + ":skip:" + busyDay;
        assertThat(count(admin, key)).as("oluşturma + iki çalıştırma → tek bildirim").isEqualTo(1);
        // Personele / yolculara gitmez.
        assertThat(countLikeAll(key)).isEqualTo(countAdminsWithKey(key));

        // Planın aracı sonradan pasif: yeni günler atlanır, nedeni döner.
        crew.vehicle.setActive(false);
        vehicleRepository.save(crew.vehicle);
        LocalDate later = today.plusDays(7);
        setToday(later);
        ServicePlanGenerator.Result laterResult = generator.run(later);
        assertThat(laterResult.created()).isZero();
        List<SkippedPlanDay> inactiveSkips = skippedOf(laterResult, planId).stream()
                .filter(s -> s.date().isAfter(today.plusDays(13))).toList();
        assertThat(inactiveSkips).extracting(SkippedPlanDay::date)
                .containsExactlyElementsOf(weekdaysBetween(today.plusDays(14), today.plusDays(20)));
        assertThat(inactiveSkips).allSatisfy(s -> assertThat(s.reason()).isEqualTo("Planın aracı pasif."));
        assertThat(count(admin, "service-plan:" + planId + ":skip:" + today.plusDays(14))).isEqualTo(1);
    }

    private long countAdminsWithKey(String key) {
        Long n = jdbc.queryForObject("SELECT count(*) FROM notification n JOIN app_user u ON u.id = n.recipient_user_id "
                + "WHERE n.event_key = ? AND u.role = 'ADMIN'", Long.class, key);
        return n == null ? 0 : n;
    }

    // ------------------------------------------------------------------ tatil takvimi

    @Test
    void holidays_rangeCreate_skippedDates_validation_list() {
        LocalDate today = newToday();
        LocalDate a = today.plusDays(30);
        JsonNode first = addHoliday(a, a.plusDays(2), "Ara tatil");
        assertThat(first.get("created").size()).isEqualTo(3);
        assertThat(first.get("skippedDates").size()).isZero();
        assertThat(first.get("created").get(0).get("date").asString()).isEqualTo(a.toString());
        assertThat(first.get("created").get(0).get("name").asString()).isEqualTo("Ara tatil");

        JsonNode second = addHoliday(a.plusDays(2), a.plusDays(3), "Uzatma");
        assertThat(second.get("created").size()).isEqualTo(1);
        assertThat(second.get("created").get(0).get("date").asString()).isEqualTo(a.plusDays(3).toString());
        assertThat(second.get("skippedDates").size()).isEqualTo(1);
        assertThat(second.get("skippedDates").get(0).asString()).isEqualTo(a.plusDays(2).toString());

        JsonNode none = addHoliday(a, null, "Tekrar");
        assertThat(none.get("created").size()).isZero();
        assertThat(none.get("skippedDates").size()).isEqualTo(1);

        // En çok 60 gün.
        LocalDate b = today.plusDays(100);
        assertThat(status(admin(), HttpMethod.POST, HOLIDAYS, map("from", b.toString(), "to",
                b.plusDays(60).toString(), "name", "Uzun"))).isEqualTo(400);
        assertThat(addHoliday(b, b.plusDays(59), "Yaz").get("created").size()).isEqualTo(60);
        // to < from, boş ad, 100+ karakter ad, from yok → 400.
        assertThat(status(admin(), HttpMethod.POST, HOLIDAYS, map("from", today.plusDays(50).toString(), "to",
                today.plusDays(49).toString(), "name", "Ters"))).isEqualTo(400);
        assertThat(status(admin(), HttpMethod.POST, HOLIDAYS, map("from", today.plusDays(50).toString(),
                "name", "  "))).isEqualTo(400);
        assertThat(status(admin(), HttpMethod.POST, HOLIDAYS, map("from", today.plusDays(50).toString(),
                "name", "x".repeat(101)))).isEqualTo(400);
        assertThat(status(admin(), HttpMethod.POST, HOLIDAYS, map("name", "Tarihsiz"))).isEqualTo(400);

        // Liste: yıla göre, tarih sırasıyla.
        int year = a.getYear();
        JsonNode list = json(call(admin(), HttpMethod.GET, HOLIDAYS + "?year=" + year, null), HttpStatus.OK);
        List<LocalDate> listed = new ArrayList<>();
        list.forEach(n -> listed.add(LocalDate.parse(n.get("date").asString())));
        assertThat(listed).isSorted().contains(a, a.plusDays(1), a.plusDays(2), a.plusDays(3));
        assertThat(listed).allSatisfy(d -> assertThat(d.getYear()).isEqualTo(year));

        assertThat(status(admin(), HttpMethod.DELETE, HOLIDAYS + "/999999999", null)).isEqualTo(404);
    }

    @Test
    void holidayCreate_removesPlanTrips_onlyOneSummaryPerRecipient_deleteRegenerates() {
        LocalDate today = newToday();
        Route route = namedRoute("Tatilli", RouteDirection.MORNING, null);
        Family family = family(route, today.minusDays(30));
        Crew crew = crew();
        long planId = createPlan(planBody(route, crew, "07:00", MON_FRI, today, today.plusDays(60))).get("id")
                .asLong();
        Map<LocalDate, Long> byDate = new HashMap<>();
        planTrips(planId).forEach(r -> byDate.put(dateOf(r), idOf(r)));
        long withIncident = byDate.get(today.plusDays(1));
        addIncident(withIncident);
        long manual = byDate.get(today.plusDays(2));
        json(call(admin(), HttpMethod.PATCH, "/api/trips/" + manual, map("plannedStartTime", "07:20")), HttpStatus.OK);

        JsonNode created = addHoliday(today.plusDays(1), today.plusDays(2), "Ara tatil");
        long firstId = created.get("created").get(0).get("id").asLong();
        long secondId = created.get("created").get(1).get("id").asLong();

        Map<LocalDate, Map<String, Object>> after = new HashMap<>();
        planTrips(planId).forEach(r -> after.put(dateOf(r), r));
        assertThat(after.get(today.plusDays(1)).get("status")).isEqualTo("CANCELLED");
        assertThat(after.get(today.plusDays(1)).get("cancellation_reason")).isEqualTo("Tatil: Ara tatil");
        assertThat(after).as("elle değiştirilmiş sefer de kaldırılır").doesNotContainKey(today.plusDays(2));
        assertThat(after.get(today.plusDays(3)).get("status")).isEqualTo("PLANNED");
        assertThat(countLikeAll("trip:" + withIncident + ":cancelled")).isZero();

        for (User u : List.of(family.parentUser, family.studentUser, crew.driver.getUser(), crew.hostess.getUser())) {
            assertThat(count(u, "service-holiday:" + firstId + ":" + u.getId())).as("alıcı " + u.getRole())
                    .isEqualTo(1);
            assertThat(countLike(u, "service-holiday:%")).as("kişi başı tek özet").isEqualTo(1);
        }
        String body = bodies(family.parentUser, "service-holiday:%").get(0);
        assertThat(body).contains("Ara tatil").contains("servis yok")
                .contains(String.valueOf(today.plusDays(1).getDayOfMonth()))
                .contains(String.valueOf(today.plusDays(2).getDayOfMonth()));

        // Tatil silinince (ufuk içi) o gün yeniden üretilir; bağlı kaydı olduğu için iptal edilen gün yeniden üretilmez.
        assertThat(status(admin(), HttpMethod.DELETE, HOLIDAYS + "/" + secondId, null)).isEqualTo(204);
        List<Map<String, Object>> regenerated = planTrips(planId).stream()
                .filter(r -> dateOf(r).equals(today.plusDays(2))).toList();
        assertThat(regenerated).hasSize(1);
        assertThat(regenerated.get(0).get("status")).isEqualTo("PLANNED");
        assertThat(regenerated.get(0).get("manually_modified")).isEqualTo(false);
        assertThat(regenerated.get(0).get("planned_start_time").toString()).startsWith("07:00");

        assertThat(status(admin(), HttpMethod.DELETE, HOLIDAYS + "/" + firstId, null)).isEqualTo(204);
        List<Map<String, Object>> day1 = planTrips(planId).stream()
                .filter(r -> dateOf(r).equals(today.plusDays(1))).toList();
        assertThat(day1).hasSize(1);
        assertThat(day1.get(0).get("status")).isEqualTo("CANCELLED");
    }

    @Test
    void holidayOnPastDate_isRecorded_butTripUntouched_andNoNotification() {
        LocalDate today = newToday();
        Route route = namedRoute("GeçmişTatil", RouteDirection.MORNING, null);
        Family family = family(route, today.minusDays(30));
        Crew crew = crew();
        long planId = createPlan(planBody(route, crew, "07:00", MON_FRI, today, today.plusDays(60))).get("id")
                .asLong();
        LocalDate pastDay = today.plusDays(1);
        long pastTrip = planTrips(planId).stream().filter(r -> dateOf(r).equals(pastDay)).findFirst()
                .map(AbstractServicePlanTest::idOf).orElseThrow();

        setToday(today.plusDays(3));
        JsonNode created = addHoliday(pastDay, null, "Geçmiş tatil");
        assertThat(created.get("created").size()).isEqualTo(1);
        long holidayId = created.get("created").get(0).get("id").asLong();
        assertThat(created.get("created").get(0).get("date").asString()).isEqualTo(pastDay.toString());

        Map<String, Object> row = planTrips(planId).stream().filter(r -> idOf(r) == pastTrip).findFirst().orElseThrow();
        assertThat(row.get("status")).isEqualTo("PLANNED");
        assertThat(row.get("cancellation_reason")).isNull();
        assertThat(countLikeAll("service-holiday:" + holidayId + ":%")).isZero();
        assertThat(countLike(family.parentUser, "service-holiday:%")).isZero();
        assertThat(countLike(crew.driver.getUser(), "service-holiday:%")).isZero();
    }

    @Test
    void holidayWithoutPlanTrips_sendsNoNotification() {
        LocalDate today = newToday();
        Route route = namedRoute("Elle", RouteDirection.MORNING, null);
        Crew crew = crew();
        JsonNode manual = manualTrip(route, crew, today.plusDays(1), "07:00");
        JsonNode created = addHoliday(today.plusDays(1), null, "Boş gün");
        long holidayId = created.get("created").get(0).get("id").asLong();
        // Elle açılmış (plansız) sefer tatilden etkilenmez.
        assertThat(routeTrips(route.getId())).singleElement()
                .satisfies(r -> assertThat(r.get("status")).isEqualTo("PLANNED"));
        assertThat(manual.get("servicePlanId").isNull()).isTrue();
        assertThat(countLikeAll("service-holiday:" + holidayId + ":%")).isZero();
    }

    // ------------------------------------------------------------------ aylık takvim

    @Test
    void calendar_cellKinds_holidays_cancelledAndManualTrips() {
        LocalDate today = newToday();
        LocalDate horizonEnd = today.plusDays(13);
        LocalDate validTo = today.plusDays(40);
        Route route = namedRoute("Takvim", RouteDirection.MORNING, LocalTime.of(8, 0));
        Crew crew = crew();
        LocalDate holidayInside = today.plusDays(2);
        LocalDate holidayOutside = today.plusDays(15);
        addHoliday(holidayInside, null, "İçeride");
        addHoliday(holidayOutside, null, "Dışarıda");
        long planId = createPlan(planBody(route, crew, "07:00", MON_FRI, today, validTo)).get("id").asLong();
        Map<LocalDate, Long> byDate = new HashMap<>();
        planTrips(planId).forEach(r -> byDate.put(dateOf(r), idOf(r)));
        long cancelled = byDate.get(today.plusDays(3));
        json(call(admin(), HttpMethod.POST, "/api/trips/bulk-cancel", map("tripIds", List.of(cancelled))),
                HttpStatus.OK);
        Route manualRoute = namedRoute("ElleTakvim", RouteDirection.MORNING, LocalTime.of(8, 0));
        long manualId = manualTrip(manualRoute, crew(), today.plusDays(1), "07:00").get("id").asLong();

        Map<LocalDate, JsonNode> cells = new HashMap<>();
        Map<LocalDate, JsonNode> manualCells = new HashMap<>();
        Map<LocalDate, JsonNode> days = new HashMap<>();
        for (YearMonth m = YearMonth.from(today); !m.isAfter(YearMonth.from(validTo.plusDays(1))); m = m.plusMonths(1)) {
            JsonNode cal = json(call(admin(), HttpMethod.GET, PLANS + "/calendar?month=" + m, null), HttpStatus.OK);
            assertThat(cal.get("month").asString()).isEqualTo(m.toString());
            assertThat(cal.get("days").size()).isEqualTo(m.lengthOfMonth());
            cal.get("days").forEach(d -> days.put(LocalDate.parse(d.get("date").asString()), d));
            for (JsonNode row : cal.get("routes")) {
                if (row.get("routeId").asLong() == route.getId()) {
                    assertThat(row.get("routeName").asString()).isEqualTo(route.getName());
                    assertThat(row.get("direction").asString()).isEqualTo("MORNING");
                    assertThat(row.get("targetTime").asString()).startsWith("08:00");
                    assertThat(row.get("cells").size()).as("günde tek sefer → ay uzunluğu kadar hücre")
                            .isEqualTo(m.lengthOfMonth());
                    row.get("cells").forEach(c -> cells.put(LocalDate.parse(c.get("date").asString()), c));
                }
                if (row.get("routeId").asLong() == manualRoute.getId()) {
                    row.get("cells").forEach(c -> manualCells.put(LocalDate.parse(c.get("date").asString()), c));
                }
            }
        }
        assertThat(days.get(holidayInside).get("holiday").get("name").asString()).isEqualTo("İçeride");
        assertThat(days.get(holidayOutside).get("holiday").get("name").asString()).isEqualTo("Dışarıda");
        assertThat(days.get(today).get("holiday").isNull()).isTrue();
        assertThat(days.get(today).get("weekday").asString()).isEqualTo("MONDAY");

        for (Map.Entry<LocalDate, JsonNode> e : cells.entrySet()) {
            LocalDate d = e.getKey();
            JsonNode c = e.getValue();
            boolean weekday = d.getDayOfWeek() != DayOfWeek.SATURDAY && d.getDayOfWeek() != DayOfWeek.SUNDAY;
            String expected;
            if (d.isBefore(today) || d.isAfter(validTo) || !weekday || d.equals(holidayInside)
                    || d.equals(holidayOutside)) {
                expected = "NONE";
            } else if (!d.isAfter(horizonEnd)) {
                expected = "TRIP";
            } else {
                expected = "PROJECTED";
            }
            assertThat(c.get("kind").asString()).as("gün " + d).isEqualTo(expected);
            switch (expected) {
                case "TRIP" -> {
                    assertThat(c.get("tripId").asLong()).isEqualTo(byDate.get(d));
                    assertThat(c.get("servicePlanId").asLong()).isEqualTo(planId);
                    assertThat(c.get("vehiclePlate").asString()).isEqualTo(crew.vehicle.getPlate());
                    assertThat(c.get("driverFullName").asString()).isEqualTo(crew.driver.getUser().getFullName());
                    assertThat(c.get("hostessFullName").asString()).isEqualTo(crew.hostess.getUser().getFullName());
                    assertThat(c.get("manuallyModified").asBoolean()).isFalse();
                    assertThat(c.get("status").asString()).isEqualTo(d.equals(today.plusDays(3)) ? "CANCELLED"
                            : "PLANNED");
                }
                case "PROJECTED" -> {
                    assertThat(c.get("tripId").isNull()).isTrue();
                    assertThat(c.get("status").isNull()).isTrue();
                    assertThat(c.get("servicePlanId").asLong()).isEqualTo(planId);
                    assertThat(c.get("plannedStartTime").asString()).startsWith("07:00");
                    assertThat(c.get("vehiclePlate").asString()).isEqualTo(crew.vehicle.getPlate());
                    assertThat(c.get("driverFullName").asString()).isEqualTo(crew.driver.getUser().getFullName());
                }
                default -> {
                    assertThat(c.get("tripId").isNull()).isTrue();
                    assertThat(c.get("servicePlanId").isNull()).isTrue();
                }
            }
        }
        JsonNode manualCell = manualCells.get(today.plusDays(1));
        assertThat(manualCell.get("kind").asString()).isEqualTo("TRIP");
        assertThat(manualCell.get("tripId").asLong()).isEqualTo(manualId);
        assertThat(manualCell.get("servicePlanId").isNull()).isTrue();
        assertThat(manualCells.get(today.plusDays(2)).get("kind").asString()).isEqualTo("NONE");
    }

    @Test
    void calendar_rowOrder_inactiveRoutes_twoTripsSameDay_badMonth() {
        LocalDate today = newToday();
        Route c = namedRoute("Zeytin", RouteDirection.MORNING, LocalTime.of(5, 1));
        Route a = namedRoute("Çam", RouteDirection.MORNING, LocalTime.of(5, 2));
        Route b = namedRoute("Dağ", RouteDirection.MORNING, LocalTime.of(5, 2));
        Route e = namedRoute("Ana", RouteDirection.MORNING, null);
        Route d = namedRoute("Ağaç", RouteDirection.AFTERNOON, LocalTime.of(4, 0));
        Route inactiveNoTrips = namedRoute("PasifBoş", RouteDirection.MORNING, LocalTime.of(5, 3));
        inactiveNoTrips.setActive(false);
        routeRepository.save(inactiveNoTrips);
        Route inactiveWithTrip = namedRoute("PasifDolu", RouteDirection.MORNING, LocalTime.of(5, 3));
        LocalDate day = today.plusDays(1);
        long inactiveTrip = manualTrip(inactiveWithTrip, crew(), day, "07:00").get("id").asLong();
        inactiveWithTrip.setActive(false);
        routeRepository.save(inactiveWithTrip);
        // İkili öğretim: aynı güne iki sefer → aynı tarih iki kez (planlanan saate göre).
        long late = manualTrip(c, crew(), day, "13:00").get("id").asLong();
        long early = manualTrip(c, crew(), day, "06:00").get("id").asLong();

        JsonNode cal = json(call(admin(), HttpMethod.GET, PLANS + "/calendar?month=" + YearMonth.from(day), null),
                HttpStatus.OK);
        List<Long> order = new ArrayList<>();
        JsonNode rowC = null;
        JsonNode rowInactive = null;
        for (JsonNode row : cal.get("routes")) {
            long id = row.get("routeId").asLong();
            if (List.of(a.getId(), b.getId(), c.getId(), d.getId(), e.getId()).contains(id)) {
                order.add(id);
            }
            if (id == c.getId()) {
                rowC = row;
            }
            if (id == inactiveWithTrip.getId()) {
                rowInactive = row;
            }
            assertThat(id).as("seferi olmayan pasif güzergâh satırı yok").isNotEqualTo(inactiveNoTrips.getId());
        }
        assertThat(order).as("yön, hedef saat (boş en sonda), ad (tr-TR)")
                .containsExactly(c.getId(), a.getId(), b.getId(), e.getId(), d.getId());
        assertThat(rowInactive).as("o ay seferi olan pasif güzergâh satırı").isNotNull();
        List<Long> inactiveTrips = new ArrayList<>();
        rowInactive.get("cells").forEach(cell -> {
            if (!cell.get("tripId").isNull()) {
                inactiveTrips.add(cell.get("tripId").asLong());
            }
        });
        assertThat(inactiveTrips).containsExactly(inactiveTrip);

        assertThat(rowC).isNotNull();
        List<Long> dayTrips = new ArrayList<>();
        rowC.get("cells").forEach(cell -> {
            if (cell.get("date").asString().equals(day.toString())) {
                dayTrips.add(cell.get("tripId").asLong());
            }
        });
        assertThat(dayTrips).containsExactly(early, late);
        assertThat(rowC.get("cells").size()).isEqualTo(YearMonth.from(day).lengthOfMonth() + 1);

        assertThat(status(admin(), HttpMethod.GET, PLANS + "/calendar?month=2091-13", null)).isEqualTo(400);
        assertThat(status(admin(), HttpMethod.GET, PLANS + "/calendar?month=abc", null)).isEqualTo(400);
        assertThat(status(admin(), HttpMethod.GET, PLANS + "/calendar", null)).isEqualTo(400);
    }
}
