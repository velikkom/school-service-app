package com.okulservisi.backend.route.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.okulservisi.backend.route.service.AssignmentSuggester.Area;
import com.okulservisi.backend.route.service.AssignmentSuggester.Basis;
import com.okulservisi.backend.route.service.AssignmentSuggester.Candidate;
import com.okulservisi.backend.route.service.AssignmentSuggester.Result;
import com.okulservisi.backend.route.service.AssignmentSuggester.RouteInput;
import com.okulservisi.backend.route.service.AssignmentSuggester.StopPoint;
import com.okulservisi.backend.route.service.AssignmentSuggester.StudentInput;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * V24 (Sprint 7, docs/API.md §8 "Otomatik atama önerisi"): saf puanlayıcı {@link AssignmentSuggester} —
 * Spring yok, yalnız girdi → karar.
 */
class AssignmentSuggesterTest {

    /** Taban nokta; 1° enlem ≈ 111 195 m (R = 6 371 008.8 m). */
    private static final double LAT = 38.0;
    private static final double LNG = 27.0;
    private static final double METERS_PER_DEG_LAT = Math.PI / 180 * 6_371_008.8;

    /** Taban noktanın {@code meters} kuzeyi (enlem farkı). */
    private static double north(double meters) {
        return LAT + meters / METERS_PER_DEG_LAT;
    }

    private static StopPoint stopAt(String name, double metersNorth) {
        return new StopPoint(name, north(metersNorth), LNG);
    }

    private static StudentInput located(Long schoolId) {
        return new StudentInput(1L, schoolId, "İzmir", "Bornova", "Çamlık", true, LAT, LNG);
    }

    private static StudentInput unlocated(String city, String district, String neighborhood) {
        return new StudentInput(1L, null, city, district, neighborhood, true, null, null);
    }

    private static RouteInput route(long id, String name, Long schoolId, int load, Integer capacity, List<StopPoint> stops,
            List<Area> assigned) {
        return new RouteInput(id, name, schoolId, load, capacity, stops, assigned);
    }

    private static RouteInput distanceRoute(long id, String name, double metersNorth) {
        return route(id, name, null, 0, null, List.of(stopAt(name + " durak", metersNorth)), List.of());
    }

    private static List<Area> areas(int n, String city, String district, String neighborhood) {
        List<Area> list = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            list.add(new Area(city, district, neighborhood));
        }
        return list;
    }

    private static List<Long> ids(Result r) {
        List<Long> out = new ArrayList<>();
        if (r.best() != null) {
            out.add(r.best().routeId());
        }
        r.alternatives().forEach(c -> out.add(c.routeId()));
        return out;
    }

    // ---- adres / güzergâh yok ----

    @Test
    void noAddress_noSuggestion_evenWithCloseRoute() {
        StudentInput s = new StudentInput(1L, null, "İzmir", "Bornova", "Çamlık", false, LAT, LNG);
        Result r = AssignmentSuggester.suggest(s, List.of(distanceRoute(1, "Yakın", 10)));

        assertThat(r.best()).isNull();
        assertThat(r.alternatives()).isEmpty();
        assertThat(r.note()).isEqualTo(AssignmentSuggester.NOTE_NO_ADDRESS).isEqualTo("Adres yok");
    }

    @Test
    void noRoutes_nullOrEmpty_noteNoRoutes() {
        Result empty = AssignmentSuggester.suggest(located(null), List.of());
        Result nil = AssignmentSuggester.suggest(located(null), null);

        assertThat(empty.best()).isNull();
        assertThat(empty.alternatives()).isEmpty();
        assertThat(empty.note()).isEqualTo(AssignmentSuggester.NOTE_NO_ROUTES).isEqualTo("Bu yönde aktif güzergâh yok");
        assertThat(nil.note()).isEqualTo(AssignmentSuggester.NOTE_NO_ROUTES);
    }

    // ---- uygunluk: okul / kapasite ----

    @Test
    void schoolMismatch_excluded_noteNoEligible() {
        RouteInput otherSchool = route(1, "Başka okul", 20L, 0, null, List.of(stopAt("D", 100)), List.of());
        Result r = AssignmentSuggester.suggest(located(10L), List.of(otherSchool));

        assertThat(r.best()).isNull();
        assertThat(r.note()).isEqualTo(AssignmentSuggester.NOTE_NO_ELIGIBLE).isEqualTo("Uygun güzergâh yok (okul/kapasite)");
    }

    @Test
    void schoolRule_nullOnEitherSide_isEligible_sameSchoolEligible() {
        RouteInput noSchool = route(1, "Okulsuz", null, 0, null, List.of(stopAt("D", 100)), List.of());
        RouteInput school20 = route(2, "Okul 20", 20L, 0, null, List.of(stopAt("D", 200)), List.of());
        RouteInput school10 = route(3, "Okul 10", 10L, 0, null, List.of(stopAt("D", 300)), List.of());

        // Okulu olan öğrenci: okulsuz ve aynı okul aday, farklı okul değil.
        assertThat(ids(AssignmentSuggester.suggest(located(10L), List.of(noSchool, school20, school10))))
                .containsExactly(1L, 3L);
        // Okulsuz öğrenci: hepsi aday.
        assertThat(ids(AssignmentSuggester.suggest(located(null), List.of(noSchool, school20, school10))))
                .containsExactly(1L, 2L, 3L);
        assertThat(AssignmentSuggester.isEligible(located(10L), school20)).isFalse();
        assertThat(AssignmentSuggester.isEligible(located(10L), school10)).isTrue();
    }

    @Test
    void capacity_fullExcluded_belowCapacityOk_nullCapacityUnlimited() {
        RouteInput full = route(1, "Dolu", null, 16, 16, List.of(stopAt("D", 100)), List.of());
        RouteInput over = route(2, "Aşırı", null, 17, 16, List.of(stopAt("D", 100)), List.of());
        Result onlyFull = AssignmentSuggester.suggest(located(null), List.of(full, over));
        assertThat(onlyFull.best()).isNull();
        assertThat(onlyFull.note()).isEqualTo(AssignmentSuggester.NOTE_NO_ELIGIBLE);

        RouteInput oneSeat = route(3, "Bir yer", null, 15, 16, List.of(stopAt("D", 100)), List.of());
        RouteInput unknown = route(4, "Seferi yok", null, 100, null, List.of(stopAt("D", 200)), List.of());
        Result r = AssignmentSuggester.suggest(located(null), List.of(full, oneSeat, unknown));
        assertThat(ids(r)).containsExactly(3L, 4L);
        assertThat(r.best().load()).isEqualTo(15);
        assertThat(r.best().capacity()).isEqualTo(16);
        assertThat(r.alternatives().get(0).capacity()).isNull();
        assertThat(r.alternatives().get(0).load()).isEqualTo(100);
    }

    // ---- DISTANCE ----

    @Test
    void distance_picksNearestStopOfRoute_roundedMeters_andName() {
        RouteInput r1 = route(1, "Hat 1", null, 3, 16,
                List.of(stopAt("Uzak durak", 2000), stopAt("Yakın durak", 500), stopAt("Orta durak", 1200)), List.of());
        Result r = AssignmentSuggester.suggest(located(null), List.of(r1));

        Candidate best = r.best();
        assertThat(best.basis()).isEqualTo(Basis.DISTANCE);
        assertThat(best.nearestStopName()).isEqualTo("Yakın durak");
        assertThat(best.distanceMeters()).isEqualTo(500);
        assertThat(best.sameNeighborhoodCount()).isNull();
        assertThat(best.sameDistrictCount()).isNull();
        assertThat(best.routeId()).isEqualTo(1L);
        assertThat(best.routeName()).isEqualTo("Hat 1");
        assertThat(best.load()).isEqualTo(3);
        assertThat(best.capacity()).isEqualTo(16);
        assertThat(r.note()).isNull();
        assertThat(r.alternatives()).isEmpty();
    }

    @Test
    void distance_within3km_isCandidate_beyond3km_isNot_andNoNeighborhoodFallback() {
        RouteInput inside = distanceRoute(1, "İçeride", 2990);
        Result in = AssignmentSuggester.suggest(located(null), List.of(inside));
        assertThat(in.best()).isNotNull();
        assertThat(in.best().distanceMeters()).isEqualTo(2990);

        // 3 km'den uzak durak + aynı mahalleden atanmış öğrenciler: mahalleye düşülmez.
        RouteInput tooFar = route(2, "Uzak", null, 5, null, List.of(stopAt("Uzak durak", 3010)),
                areas(5, "İzmir", "Bornova", "Çamlık"));
        Result far = AssignmentSuggester.suggest(located(null), List.of(tooFar));
        assertThat(far.best()).isNull();
        assertThat(far.alternatives()).isEmpty();
        assertThat(far.note()).isEqualTo(AssignmentSuggester.NOTE_TOO_FAR_NO_NEIGHBOR)
                .isEqualTo("3 km içinde durak yok ve mahallede atanmış öğrenci yok");
        assertThat(AssignmentSuggester.MAX_DISTANCE_METERS).isEqualTo(3000.0);
    }

    @Test
    void locatedStudent_routeWithoutLocatedStops_usesNeighborhood() {
        RouteInput noStops = route(1, "Konumsuz hat", null, 2, null, List.of(), areas(2, "İzmir", "Bornova", "Çamlık"));
        Result r = AssignmentSuggester.suggest(located(null), List.of(noStops));

        assertThat(r.best().basis()).isEqualTo(Basis.NEIGHBORHOOD);
        assertThat(r.best().sameNeighborhoodCount()).isEqualTo(2);
        assertThat(r.best().distanceMeters()).isNull();
        assertThat(r.best().nearestStopName()).isNull();
    }

    @Test
    void locatedStudent_noCandidate_withRouteWithoutStopsAndNoNeighbors_noteTooFar() {
        RouteInput noStops = route(1, "Konumsuz hat", null, 0, null, null, null);
        Result r = AssignmentSuggester.suggest(located(null), List.of(noStops));
        assertThat(r.best()).isNull();
        assertThat(r.note()).isEqualTo(AssignmentSuggester.NOTE_TOO_FAR_NO_NEIGHBOR);
    }

    // ---- NEIGHBORHOOD ----

    @Test
    void neighborhood_countsSameCityDistrictNeighborhood_trNormalised() {
        StudentInput s = unlocated("İZMİR", " Bornova ", "  ÇAMLIK ");
        List<Area> assigned = List.of(
                new Area("izmir", "bornova", "çamlık"),          // eşleşir (tr-TR küçük harf)
                new Area("İzmir", "BORNOVA", "Çamlık"),          // eşleşir
                new Area("izmir", "bornova", "Kazımdirik"),      // aynı ilçe, farklı mahalle
                new Area("izmir", "Karşıyaka", "çamlık"),        // farklı ilçe: hiç sayılmaz
                new Area(null, null, null));
        Result r = AssignmentSuggester.suggest(s, List.of(route(1, "Hat", null, 5, null, List.of(), assigned)));

        Candidate best = r.best();
        assertThat(best.basis()).isEqualTo(Basis.NEIGHBORHOOD);
        assertThat(best.sameNeighborhoodCount()).isEqualTo(2);
        assertThat(best.sameDistrictCount()).isEqualTo(3);
        assertThat(best.distanceMeters()).isNull();
        assertThat(best.nearestStopName()).isNull();
        assertThat(best.load()).isEqualTo(5);
    }

    @Test
    void neighborhood_internalWhitespaceCollapsed() {
        StudentInput s = unlocated("İzmir", "Bornova", "Çamlık   Mah.");
        Result r = AssignmentSuggester.suggest(s,
                List.of(route(1, "Hat", null, 1, null, List.of(), List.of(new Area("izmir", "bornova", " çamlık mah. ")))));
        assertThat(r.best()).isNotNull();
        assertThat(r.best().sameNeighborhoodCount()).isEqualTo(1);
    }

    @Test
    void neighborhood_noMatch_noteNoLocationNoNeighbor() {
        StudentInput s = unlocated("İzmir", "Bornova", "Çamlık");
        Result r = AssignmentSuggester.suggest(s,
                List.of(route(1, "Hat", null, 1, null, List.of(stopAt("D", 10)), areas(3, "İzmir", "Bornova", "Erzene"))));

        assertThat(r.best()).isNull();
        assertThat(r.note()).isEqualTo(AssignmentSuggester.NOTE_NO_LOCATION_NO_NEIGHBOR)
                .isEqualTo("Konum yok ve mahallede atanmış öğrenci yok");
    }

    @Test
    void neighborhood_blankStudentNeighborhood_neverMatches() {
        for (String blank : new String[] {null, "", "   "}) {
            StudentInput s = unlocated("İzmir", "Bornova", blank);
            List<Area> assigned = List.of(new Area("İzmir", "Bornova", blank), new Area("İzmir", "Bornova", ""),
                    new Area("İzmir", "Bornova", null));
            Result r = AssignmentSuggester.suggest(s, List.of(route(1, "Hat", null, 3, null, List.of(), assigned)));
            assertThat(r.best()).as("mahalle=%s", blank).isNull();
            assertThat(r.note()).isEqualTo(AssignmentSuggester.NOTE_NO_LOCATION_NO_NEIGHBOR);
        }
    }

    // ---- sıralama ----

    @Test
    void ordering_distanceBeforeNeighborhood_nearerFirst() {
        StudentInput s = located(null);
        RouteInput neighborsMany = route(1, "A Mahalle", null, 0, null, List.of(), areas(9, "İzmir", "Bornova", "Çamlık"));
        RouteInput far = distanceRoute(2, "B Uzak", 2500);
        RouteInput near = distanceRoute(3, "C Yakın", 300);

        Result r = AssignmentSuggester.suggest(s, List.of(neighborsMany, far, near));

        assertThat(ids(r)).containsExactly(3L, 2L, 1L);
        assertThat(r.best().basis()).isEqualTo(Basis.DISTANCE);
        assertThat(r.alternatives()).extracting(Candidate::basis).containsExactly(Basis.DISTANCE, Basis.NEIGHBORHOOD);
    }

    @Test
    void ordering_neighborhood_moreNeighborsFirst_thenMoreSameDistrict() {
        StudentInput s = unlocated("İzmir", "Bornova", "Çamlık");
        List<Area> twoPlusDistrict = new ArrayList<>(areas(2, "İzmir", "Bornova", "Çamlık"));
        twoPlusDistrict.addAll(areas(3, "İzmir", "Bornova", "Erzene"));
        RouteInput two = route(1, "A", null, 0, null, List.of(), areas(2, "İzmir", "Bornova", "Çamlık"));
        RouteInput twoWithDistrict = route(2, "B", null, 0, null, List.of(), twoPlusDistrict);
        RouteInput three = route(3, "C", null, 0, null, List.of(), areas(3, "İzmir", "Bornova", "Çamlık"));

        Result r = AssignmentSuggester.suggest(s, List.of(two, twoWithDistrict, three));

        assertThat(ids(r)).containsExactly(3L, 2L, 1L);
        assertThat(r.best().sameNeighborhoodCount()).isEqualTo(3);
        assertThat(r.alternatives()).extracting(Candidate::sameDistrictCount).containsExactly(5, 2);
    }

    @Test
    void ordering_tieBrokenByLowerLoad_thenRouteName_thenId() {
        StudentInput s = located(null);
        RouteInput busy = route(1, "A", null, 10, null, List.of(stopAt("D", 400)), List.of());
        RouteInput light = route(2, "Z", null, 2, null, List.of(stopAt("D", 400)), List.of());
        assertThat(ids(AssignmentSuggester.suggest(s, List.of(busy, light)))).containsExactly(2L, 1L);

        RouteInput nameB = route(5, "B", null, 2, null, List.of(stopAt("D", 400)), List.of());
        RouteInput nameA = route(6, "A", null, 2, null, List.of(stopAt("D", 400)), List.of());
        assertThat(ids(AssignmentSuggester.suggest(s, List.of(nameB, nameA)))).containsExactly(6L, 5L);

        RouteInput id9 = route(9, "Aynı", null, 2, null, List.of(stopAt("D", 400)), List.of());
        RouteInput id8 = route(8, "Aynı", null, 2, null, List.of(stopAt("D", 400)), List.of());
        assertThat(ids(AssignmentSuggester.suggest(s, List.of(id9, id8)))).containsExactly(8L, 9L);

        // Mahalle eşitliğinde de düşük doluluk önce.
        StudentInput u = unlocated("İzmir", "Bornova", "Çamlık");
        RouteInput nBusy = route(11, "A", null, 7, null, List.of(), areas(2, "İzmir", "Bornova", "Çamlık"));
        RouteInput nLight = route(12, "B", null, 2, null, List.of(), areas(2, "İzmir", "Bornova", "Çamlık"));
        assertThat(ids(AssignmentSuggester.suggest(u, List.of(nBusy, nLight)))).containsExactly(12L, 11L);
    }

    @Test
    void bestPlusAtMostTwoAlternatives() {
        List<RouteInput> routes = List.of(distanceRoute(1, "R1", 900), distanceRoute(2, "R2", 100),
                distanceRoute(3, "R3", 700), distanceRoute(4, "R4", 300), distanceRoute(5, "R5", 500));
        Result r = AssignmentSuggester.suggest(located(null), routes);

        assertThat(r.best().routeId()).isEqualTo(2L);
        assertThat(r.alternatives()).hasSize(AssignmentSuggester.MAX_ALTERNATIVES).hasSize(2);
        assertThat(r.alternatives()).extracting(Candidate::routeId).containsExactly(4L, 5L);
        assertThat(r.note()).isNull();

        Result two = AssignmentSuggester.suggest(located(null), routes.subList(0, 2));
        assertThat(two.best().routeId()).isEqualTo(2L);
        assertThat(two.alternatives()).extracting(Candidate::routeId).containsExactly(1L);
    }

    @Test
    void ineligibleRoutesAreIgnored_amongEligible() {
        StudentInput s = located(10L);
        RouteInput nearButOtherSchool = route(1, "Yakın ama başka okul", 20L, 0, null, List.of(stopAt("D", 50)), List.of());
        RouteInput nearButFull = route(2, "Yakın ama dolu", null, 5, 5, List.of(stopAt("D", 60)), List.of());
        RouteInput ok = distanceRoute(3, "Uygun", 1500);
        Result r = AssignmentSuggester.suggest(s, List.of(nearButOtherSchool, nearButFull, ok));
        assertThat(ids(r)).containsExactly(3L);
    }

    // ---- yardımcılar ----

    @Test
    void haversine_knownDistances() {
        assertThat(AssignmentSuggester.haversineMeters(LAT, LNG, LAT, LNG)).isEqualTo(0.0);
        assertThat(AssignmentSuggester.haversineMeters(LAT, LNG, north(1000), LNG)).isCloseTo(1000.0, within(0.01));
        // İzmir Konak (38.4192, 27.1287) – Bornova (38.4697, 27.2211): ≈ 9.8 km
        double d = AssignmentSuggester.haversineMeters(38.4192, 27.1287, 38.4697, 27.2211);
        assertThat(d).isBetween(9_500.0, 10_100.0);
        assertThat(AssignmentSuggester.haversineMeters(38.4697, 27.2211, 38.4192, 27.1287)).isCloseTo(d, within(1e-6));
    }

    @Test
    void normalize_trimsCollapsesAndLowercasesTurkish() {
        assertThat(AssignmentSuggester.normalize("  ÇAMLIK   MAH. ")).isEqualTo("çamlık mah.");
        assertThat(AssignmentSuggester.normalize("İZMİR")).isEqualTo("izmir");
        assertThat(AssignmentSuggester.normalize(null)).isEmpty();
    }
}
