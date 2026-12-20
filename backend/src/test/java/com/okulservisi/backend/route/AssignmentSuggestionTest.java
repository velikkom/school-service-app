package com.okulservisi.backend.route;

import static org.assertj.core.api.Assertions.assertThat;

import com.okulservisi.backend.route.dto.response.AssignmentSuggestionOption;
import com.okulservisi.backend.route.dto.response.AssignmentSuggestionRow;
import com.okulservisi.backend.route.entity.Route;
import com.okulservisi.backend.route.entity.RouteDirection;
import com.okulservisi.backend.route.entity.Stop;
import com.okulservisi.backend.route.service.AssignmentSuggester;
import com.okulservisi.backend.school.entity.School;
import com.okulservisi.backend.school.repository.SchoolRepository;
import com.okulservisi.backend.student.entity.Student;
import com.okulservisi.backend.support.AbstractOperationsTest;
import com.okulservisi.backend.trip.entity.Trip;
import com.okulservisi.backend.trip.entity.TripStatus;
import com.okulservisi.backend.user.entity.Role;
import com.okulservisi.backend.user.entity.User;
import com.okulservisi.backend.vehicle.entity.Vehicle;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

/**
 * V24 (Sprint 7, docs/API.md §8 "Otomatik atama önerisi"): {@code GET /api/assignments/suggestions} — yalnız ADMIN,
 * yalnız okur; o yön+tarihte ataması olmayan aktif öğrencilere DISTANCE/NEIGHBORHOOD önerisi.
 *
 * <p>Paylaşılan Testcontainers DB'de başka testlerin güzergâhları da adaydır; bu yüzden her test kendine rastgele
 * bir coğrafi taban (başka testlerin koordinatlarından uzak) ve benzersiz mahalle adı kullanır ve yalnız kendi
 * öğrencilerinin satırlarına bakar.
 */
class AssignmentSuggestionTest extends AbstractOperationsTest {

    /** 1° enlem ≈ 111 195 m. */
    private static final double METERS_PER_DEG_LAT = Math.PI / 180 * 6_371_008.8;

    @Autowired private SchoolRepository schoolRepository;

    private double baseLat;
    private double baseLng;

    /** Diğer testlerin İzmir/İstanbul koordinatlarından uzak, test başına rastgele bir taban. */
    private void newBase() {
        baseLat = 36.6 + ThreadLocalRandom.current().nextDouble() * 2.5;
        baseLng = 31.0 + ThreadLocalRandom.current().nextDouble() * 12.0;
    }

    private static BigDecimal dec(double v) {
        return BigDecimal.valueOf(v).setScale(6, RoundingMode.HALF_UP);
    }

    private double north(double meters) {
        return baseLat + meters / METERS_PER_DEG_LAT;
    }

    private static String tag() {
        return UUID.randomUUID().toString().substring(0, 8);
    }

    private School school() {
        School s = new School();
        s.setName("Öneri Okulu " + UUID.randomUUID());
        s.setActive(true);
        return schoolRepository.save(s);
    }

    private Route route(RouteDirection direction, String name, School school) {
        Route r = new Route();
        r.setName(name + " " + tag());
        r.setDirection(direction);
        r.setSchool(school);
        r.setActive(true);
        return routeRepository.save(r);
    }

    private Stop locatedStop(Route route, String name, int seq, double metersNorth) {
        Stop s = new Stop();
        s.setRoute(route);
        s.setName(name);
        s.setSequenceNo(seq);
        s.setPlannedTime(LocalTime.of(7, seq));
        s.setLatitude(dec(north(metersNorth)));
        s.setLongitude(dec(baseLng));
        return stopRepository.save(s);
    }

    private Student student(String name, School school, String neighborhood, String line, boolean located) {
        Student s = new Student();
        s.setFullName(name + " " + tag());
        s.setBirthDate(LocalDate.of(2015, 6, 1));
        s.setActive(true);
        s.setSchool(school);
        s.setCity("Konya");
        s.setDistrict("Selçuklu");
        s.setNeighborhood(neighborhood);
        s.setAddressLine(line);
        if (located) {
            s.setLatitude(dec(baseLat));
            s.setLongitude(dec(baseLng));
        }
        return studentRepository.save(s);
    }

    private Vehicle vehicle(int capacity) {
        Vehicle v = vehicle();
        v.setCapacity(capacity);
        return vehicleRepository.save(v);
    }

    private Trip trip(Route route, Vehicle vehicle, LocalDate date, TripStatus status) {
        Trip t = new Trip();
        t.setRoute(route);
        t.setVehicle(vehicle);
        t.setDriver(driver());
        t.setBusinessDate(date);
        t.setDirection(route.getDirection());
        t.setStatus(status);
        return tripRepository.save(t);
    }

    private ResponseEntity<AssignmentSuggestionRow[]> call(User user, String query) {
        return restTemplate().exchange("/api/assignments/suggestions?" + query, HttpMethod.GET,
                new HttpEntity<>(auth(user)), AssignmentSuggestionRow[].class);
    }

    private List<AssignmentSuggestionRow> suggestions(User admin, RouteDirection direction, LocalDate date) {
        ResponseEntity<AssignmentSuggestionRow[]> r = call(admin, "direction=" + direction + "&date=" + date);
        assertThat(r.getStatusCode()).isEqualTo(HttpStatus.OK);
        return Arrays.asList(r.getBody());
    }

    private static Optional<AssignmentSuggestionRow> rowOf(List<AssignmentSuggestionRow> rows, Student s) {
        return rows.stream().filter(r -> r.studentId().equals(s.getId())).findFirst();
    }

    private static AssignmentSuggestionRow row(List<AssignmentSuggestionRow> rows, Student s) {
        return rowOf(rows, s).orElseThrow(() -> new AssertionError("Öneri satırı yok: " + s.getFullName()));
    }

    @Test
    void suggestions_areAdminOnly() {
        for (Role role : List.of(Role.PARENT, Role.DRIVER, Role.HOSTESS, Role.STUDENT)) {
            ResponseEntity<String> r = restTemplate().exchange("/api/assignments/suggestions?direction=MORNING",
                    HttpMethod.GET, new HttpEntity<>(auth(user(role))), String.class);
            assertThat(r.getStatusCode()).as(role.name()).isEqualTo(HttpStatus.FORBIDDEN);
        }
        ResponseEntity<String> anonymous = restTemplate().getForEntity("/api/assignments/suggestions?direction=MORNING",
                String.class);
        assertThat(anonymous.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        ResponseEntity<AssignmentSuggestionRow[]> ok = call(user(Role.ADMIN), "direction=MORNING");
        assertThat(ok.getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    void distanceSuggestion_nearestStop_andAssignedStudentsExcluded_perDirection() {
        newBase();
        User admin = user(Role.ADMIN);
        String nb = "Mesafe Mah. " + tag();
        Route morning = route(RouteDirection.MORNING, "Sabah Hat", null);
        locatedStop(morning, "Uzak durak", 1, 2500);
        Stop near = locatedStop(morning, "Çamlık Sitesi kapısı", 2, 350);
        Route afternoon = route(RouteDirection.AFTERNOON, "Akşam Hat", null);
        Stop aStop = locatedStop(afternoon, "Akşam durak", 1, 100);

        Student free = student("Serbest", null, nb, "1. Sk. 1", true);
        Student assignedMorning = student("Sabahçı", null, nb, "1. Sk. 2", true);
        Student assignedAfternoon = student("Akşamcı", null, nb, "1. Sk. 3", true);
        Student ended = student("Bitmiş", null, nb, "1. Sk. 4", true);
        assign(assignedMorning, near, today().minusDays(5), null);
        assign(assignedAfternoon, aStop, today().minusDays(5), null);
        assign(ended, near, today().minusDays(30), today().minusDays(1)); // bugün geçerli değil

        List<AssignmentSuggestionRow> rows = suggestions(admin, RouteDirection.MORNING, today());

        assertThat(rowOf(rows, assignedMorning)).isEmpty();
        AssignmentSuggestionRow r = row(rows, free);
        assertThat(r.hasAddress()).isTrue();
        assertThat(r.hasLocation()).isTrue();
        assertThat(r.district()).isEqualTo("Selçuklu");
        assertThat(r.neighborhood()).isEqualTo(nb);
        assertThat(r.note()).isNull();
        AssignmentSuggestionOption best = r.best();
        assertThat(best.routeId()).isEqualTo(morning.getId());
        assertThat(best.routeName()).isEqualTo(morning.getName());
        assertThat(best.basis()).isEqualTo("DISTANCE");
        assertThat(best.nearestStopName()).isEqualTo("Çamlık Sitesi kapısı");
        assertThat(best.distanceMeters()).isBetween(349, 351);
        assertThat(best.sameNeighborhoodCount()).isNull();
        assertThat(best.load()).isEqualTo(1); // yalnız sabahçı; bitmiş atama sayılmaz
        assertThat(best.capacity()).isNull(); // sefer yok
        assertThat(r.alternatives()).isEmpty();

        // Akşamda yalnız akşam ataması olan elenir; sabahçı akşam için önerilir.
        assertThat(row(rows, assignedAfternoon).best().routeId()).isEqualTo(morning.getId());
        assertThat(row(rows, ended).best().routeId()).isEqualTo(morning.getId());
        List<AssignmentSuggestionRow> pm = suggestions(admin, RouteDirection.AFTERNOON, today());
        assertThat(rowOf(pm, assignedAfternoon)).isEmpty();
        assertThat(row(pm, assignedMorning).best().routeId()).isEqualTo(afternoon.getId());
        assertThat(row(pm, assignedMorning).best().nearestStopName()).isEqualTo("Akşam durak");
    }

    @Test
    void distanceBeyond3km_noSuggestion_andNoAddress_noteAndOrdering() {
        newBase();
        User admin = user(Role.ADMIN);
        String nb = "Uzak Mah. " + tag();
        Route r = route(RouteDirection.MORNING, "Uzak Hat", null);
        locatedStop(r, "Uzak durak", 1, 3200);
        Student neighbor = student("Komşu", null, nb, "2. Sk. 1", false);
        assign(neighbor, locatedStop(r, "Uzak durak 2", 2, 3300), today().minusDays(1), null);

        Student farLocated = student("Uzakta", null, nb, "2. Sk. 2", true);
        Student noAddress = student("Adressiz", null, null, null, true);
        Student unlocatedNeighbor = student("Konumsuz komşu", null, nb, "2. Sk. 3", false);

        List<AssignmentSuggestionRow> rows = suggestions(admin, RouteDirection.MORNING, today());

        AssignmentSuggestionRow far = row(rows, farLocated);
        assertThat(far.best()).isNull();
        assertThat(far.alternatives()).isEmpty();
        assertThat(far.note()).isEqualTo(AssignmentSuggester.NOTE_TOO_FAR_NO_NEIGHBOR);

        AssignmentSuggestionRow na = row(rows, noAddress);
        assertThat(na.hasAddress()).isFalse();
        assertThat(na.best()).isNull();
        assertThat(na.note()).isEqualTo("Adres yok");

        // Konumsuz öğrenci aynı güzergâhı mahalle üzerinden alır.
        AssignmentSuggestionRow un = row(rows, unlocatedNeighbor);
        assertThat(un.hasLocation()).isFalse();
        assertThat(un.best().routeId()).isEqualTo(r.getId());
        assertThat(un.best().basis()).isEqualTo("NEIGHBORHOOD");

        // Önerisi olanlar önce, olmayanlar sonra.
        assertThat(rows.indexOf(un)).isLessThan(rows.indexOf(far));
        assertThat(rows.indexOf(un)).isLessThan(rows.indexOf(na));
        int lastWithBest = -1;
        int firstWithout = Integer.MAX_VALUE;
        for (int i = 0; i < rows.size(); i++) {
            if (rows.get(i).best() != null) {
                lastWithBest = i;
            } else {
                firstWithout = Math.min(firstWithout, i);
            }
        }
        assertThat(lastWithBest).isLessThan(firstWithout);
    }

    @Test
    void neighborhoodSuggestion_countsActiveAssignedFromSameNeighborhood_caseInsensitive() {
        newBase();
        User admin = user(Role.ADMIN);
        String nb = "Çamlık " + tag();
        Route r = route(RouteDirection.MORNING, "Mahalle Hat", null);
        Stop plain = stop(r, 1); // konumsuz durak
        Student n1 = student("Komşu 1", null, nb, "3. Sk. 1", false);
        Student n2 = student("Komşu 2", null, nb.toUpperCase(java.util.Locale.forLanguageTag("tr-TR")), "3. Sk. 2", false);
        Student other = student("Başka mahalle", null, "Başka " + tag(), "3. Sk. 3", false);
        assign(n1, plain, today().minusDays(3), null);
        assign(n2, plain, today().minusDays(3), null);
        assign(other, plain, today().minusDays(3), null);

        Student candidate = student("Yeni", null, "  " + nb + "  ", "3. Sk. 9", false);
        List<AssignmentSuggestionRow> rows = suggestions(admin, RouteDirection.MORNING, today());

        AssignmentSuggestionOption best = row(rows, candidate).best();
        assertThat(best.routeId()).isEqualTo(r.getId());
        assertThat(best.basis()).isEqualTo("NEIGHBORHOOD");
        assertThat(best.sameNeighborhoodCount()).isEqualTo(2);
        assertThat(best.distanceMeters()).isNull();
        assertThat(best.nearestStopName()).isNull();
        assertThat(best.load()).isEqualTo(3);
        assertThat(row(rows, candidate).hasLocation()).isFalse();
    }

    @Test
    void schoolMismatch_excludesRoute_sameSchoolAndSchoollessStudentGetIt() {
        newBase();
        User admin = user(Role.ADMIN);
        School s1 = school();
        School s2 = school();
        String nb = "Okul Mah. " + tag();
        Route r = route(RouteDirection.MORNING, "Okul 1 Hat", s1);
        locatedStop(r, "Okul durağı", 1, 200);

        Student sameSchool = student("Aynı okul", s1, nb, "4. Sk. 1", true);
        Student otherSchool = student("Başka okul", s2, nb, "4. Sk. 2", true);
        Student noSchool = student("Okulsuz", null, nb, "4. Sk. 3", true);

        List<AssignmentSuggestionRow> rows = suggestions(admin, RouteDirection.MORNING, today());

        assertThat(row(rows, sameSchool).best().routeId()).isEqualTo(r.getId());
        assertThat(row(rows, sameSchool).schoolId()).isEqualTo(s1.getId());
        assertThat(row(rows, sameSchool).schoolName()).isEqualTo(s1.getName());
        assertThat(row(rows, noSchool).best().routeId()).isEqualTo(r.getId());
        AssignmentSuggestionRow mismatch = row(rows, otherSchool);
        assertThat(mismatch.best()).isNull();
        assertThat(mismatch.alternatives()).isEmpty();
        assertThat(mismatch.note()).isNotNull();
    }

    @Test
    void capacity_comesFromLatestTripVehicle_andFullRouteIsExcluded() {
        newBase();
        User admin = user(Role.ADMIN);
        String nb = "Kapasite Mah. " + tag();
        Route r = route(RouteDirection.MORNING, "Kapasiteli Hat", null);
        Stop near = locatedStop(r, "Kapasite durağı", 1, 300);
        trip(r, vehicle(40), today().minusDays(10), TripStatus.COMPLETED);
        trip(r, vehicle(3), today().minusDays(2), TripStatus.CANCELLED); // durum fark etmez, en son sefer
        Student a1 = student("Yolcu 1", null, nb, "5. Sk. 1", false);
        Student a2 = student("Yolcu 2", null, nb, "5. Sk. 2", false);
        assign(a1, near, today().minusDays(5), null);
        assign(a2, near, today().minusDays(5), null);
        Student candidate = student("Aday", null, nb, "5. Sk. 3", true);

        AssignmentSuggestionOption best = row(suggestions(admin, RouteDirection.MORNING, today()), candidate).best();
        assertThat(best.routeId()).isEqualTo(r.getId());
        assertThat(best.capacity()).isEqualTo(3);
        assertThat(best.load()).isEqualTo(2);

        // Son sefer aracı kapasitesine ulaşılınca güzergâh aday değildir.
        Student a3 = student("Yolcu 3", null, nb, "5. Sk. 4", false);
        assign(a3, near, today().minusDays(1), null);
        AssignmentSuggestionRow full = row(suggestions(admin, RouteDirection.MORNING, today()), candidate);
        assertThat(full.best()).isNull();

        // Daha yeni bir sefer (daha büyük araç) kapasiteyi değiştirir.
        trip(r, vehicle(20), today().plusDays(1), TripStatus.PLANNED);
        AssignmentSuggestionOption again = row(suggestions(admin, RouteDirection.MORNING, today()), candidate).best();
        assertThat(again.routeId()).isEqualTo(r.getId());
        assertThat(again.capacity()).isEqualTo(20);
        assertThat(again.load()).isEqualTo(3);
    }

    @Test
    void defaultDate_isToday_andDateParamControlsWhoIsAssigned() {
        newBase();
        User admin = user(Role.ADMIN);
        String nb = "Tarih Mah. " + tag();
        Route r = route(RouteDirection.MORNING, "Tarih Hat", null);
        Stop near = locatedStop(r, "Tarih durağı", 1, 100);
        Student fromTomorrow = student("Yarından", null, nb, "6. Sk. 1", true);
        assign(fromTomorrow, near, today().plusDays(1), null);

        ResponseEntity<AssignmentSuggestionRow[]> noDate = call(admin, "direction=MORNING");
        assertThat(noDate.getStatusCode()).isEqualTo(HttpStatus.OK);
        List<AssignmentSuggestionRow> defaultRows = Arrays.asList(noDate.getBody());
        assertThat(rowOf(defaultRows, fromTomorrow)).isPresent();
        assertThat(row(defaultRows, fromTomorrow).best().load()).isZero();

        List<AssignmentSuggestionRow> tomorrow = suggestions(admin, RouteDirection.MORNING, today().plusDays(1));
        assertThat(rowOf(tomorrow, fromTomorrow)).isEmpty();

        // Geçersiz yön 400. (Not: direction hiç verilmezse GlobalExceptionHandler MissingServletRequestParameter-
        // Exception'ı karşılamadığı için 500 döner — /board'da da aynı, üretim koduna raporlandı; burada sınanmaz.)
        ResponseEntity<String> badDirection = restTemplate().exchange("/api/assignments/suggestions?direction=NOON",
                HttpMethod.GET, new HttpEntity<>(auth(admin)), String.class);
        assertThat(badDirection.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void inactiveStudentsAndInactiveRoutes_areIgnored() {
        newBase();
        User admin = user(Role.ADMIN);
        String nb = "Pasif Mah. " + tag();
        Route inactive = route(RouteDirection.MORNING, "Pasif Hat", null);
        locatedStop(inactive, "Pasif durak", 1, 100);
        inactive.setActive(false);
        routeRepository.save(inactive);
        Student passive = student("Pasif öğrenci", null, nb, "7. Sk. 1", true);
        passive.setActive(false);
        studentRepository.save(passive);
        Student active = student("Aktif öğrenci", null, nb, "7. Sk. 2", true);

        List<AssignmentSuggestionRow> rows = suggestions(admin, RouteDirection.MORNING, today());
        assertThat(rowOf(rows, passive)).isEmpty();
        assertThat(row(rows, active).best()).isNull();
    }

    @Test
    void suggestions_doNotWrite() {
        newBase();
        User admin = user(Role.ADMIN);
        String nb = "Salt Okur Mah. " + tag();
        Route r = route(RouteDirection.MORNING, "Salt Okur Hat", null);
        locatedStop(r, "Durak", 1, 100);
        Student s = student("Okunan", null, nb, "8. Sk. 1", true);

        long stopsBefore = stopRepository.count();
        long assignmentsBefore = assignmentRepository.count();
        long routesBefore = routeRepository.count();
        long studentsBefore = studentRepository.count();

        List<AssignmentSuggestionRow> rows = suggestions(admin, RouteDirection.MORNING, today());
        assertThat(row(rows, s).best().routeId()).isEqualTo(r.getId());
        suggestions(admin, RouteDirection.AFTERNOON, today());

        assertThat(stopRepository.count()).isEqualTo(stopsBefore);
        assertThat(assignmentRepository.count()).isEqualTo(assignmentsBefore);
        assertThat(routeRepository.count()).isEqualTo(routesBefore);
        assertThat(studentRepository.count()).isEqualTo(studentsBefore);
        assertThat(assignmentRepository.findByStudentIdAndDirection(s.getId(), RouteDirection.MORNING)).isEmpty();
    }
}
