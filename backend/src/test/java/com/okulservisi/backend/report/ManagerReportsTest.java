package com.okulservisi.backend.report;

import static org.assertj.core.api.Assertions.assertThat;

import com.okulservisi.backend.auth.security.JwtService;
import com.okulservisi.backend.support.AbstractIntegrationTest;
import com.okulservisi.backend.support.TestUsers;
import com.okulservisi.backend.user.entity.Role;
import com.okulservisi.backend.user.entity.User;
import com.okulservisi.backend.user.repository.UserRepository;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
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
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * docs/API.md §31 "Yönetici raporları" (Sprint 11) — devam, dakiklik, doluluk, aylık özet ve CSV.
 *
 * <p><b>İzolasyon:</b> Testcontainers Postgres'i diğer test sınıflarıyla paylaşılır. Her test kendine ait,
 * başka hiçbir testin kullanmadığı bir ayda (2093/2094 yılları) veri kurar; tarih aralığına bağlı raporlar
 * (devam, dakiklik, aylık özet işlem/finans kalemleri) bu sayede MUTLAK değerlerle doğrulanır. Tarihten
 * bağımsız kısımlar (doluluk: tüm aktif güzergâhlar; aylık özet {@code receivableTotal}: anlık toplam alacak)
 * ya {@code routeId} filtresiyle ya da kendi güzergâhlarımız süzülerek / §14 receivables ile karşılaştırılarak
 * doğrulanır.
 *
 * <p>Fikstür, durum/saat/voided/düzeltme alanlarını tam kontrol edebilmek için doğrudan JDBC ile yazılır.
 */
class ManagerReportsTest extends AbstractIntegrationTest {

    private static final ZoneId ISTANBUL = ZoneId.of("Europe/Istanbul");

    @Autowired private UserRepository userRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JwtService jwtService;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private ObjectMapper objectMapper;

    // ------------------------------------------------------------------------------------------------
    // Fikstür yardımcıları
    // ------------------------------------------------------------------------------------------------

    private final Map<Long, Long> stopOfRoute = new HashMap<>();

    private static String uid() {
        return UUID.randomUUID().toString().substring(0, 8);
    }

    private User admin() {
        return TestUsers.createUser(userRepository, passwordEncoder, Role.ADMIN, true);
    }

    private HttpHeaders auth(User user) {
        HttpHeaders headers = new HttpHeaders();
        headers.set("Authorization",
                "Bearer " + jwtService.generateAccessToken(user.getId(), user.getEmail(), user.getRole()));
        return headers;
    }

    private long school(String name) {
        return jdbc.queryForObject("insert into school (name) values (?) returning id", Long.class, name);
    }

    private long route(String name, String direction, boolean active) {
        long id = jdbc.queryForObject("insert into route (name, direction, is_active) values (?, ?, ?) returning id",
                Long.class, name, direction, active);
        long stopId = jdbc.queryForObject("insert into stop (route_id, name, sequence_no, planned_time) "
                + "values (?, ?, 1, ?) returning id", Long.class, id, "Durak " + uid(), LocalTime.of(7, 0));
        stopOfRoute.put(id, stopId);
        return id;
    }

    private long student(String fullName, Long schoolId, String schoolName) {
        return jdbc.queryForObject("insert into student (full_name, birth_date, school_id, school_name, is_active) "
                + "values (?, ?, ?, ?, true) returning id", Long.class, fullName, LocalDate.of(2015, 6, 1), schoolId,
                schoolName);
    }

    private void assign(long studentId, long routeId, String direction, LocalDate from, LocalDate to) {
        jdbc.update("insert into student_route_assignment (student_id, route_id, stop_id, direction, valid_from, "
                + "valid_to) values (?, ?, ?, ?, ?, ?)", studentId, routeId, stopOfRoute.get(routeId), direction, from,
                to);
    }

    private long vehicle(int capacity) {
        return jdbc.queryForObject("insert into vehicle (plate, capacity) values (?, ?) returning id", Long.class,
                "RP" + uid().toUpperCase(), capacity);
    }

    private long driver(String fullName) {
        User user = TestUsers.createUser(userRepository, passwordEncoder, Role.DRIVER, true);
        jdbc.update("update app_user set full_name = ? where id = ?", fullName, user.getId());
        return jdbc.queryForObject("insert into driver (user_id, license_no) values (?, ?) returning id", Long.class,
                user.getId(), "LIC-" + uid());
    }

    /** {@code startedLocal} Europe/Istanbul yerel saatidir (null → başlamamış). */
    private long trip(long routeId, String direction, long vehicleId, long driverId, LocalDate date,
            LocalTime planned, LocalDateTime startedLocal, String status) {
        OffsetDateTime started = startedLocal == null ? null : startedLocal.atZone(ISTANBUL).toOffsetDateTime();
        return jdbc.queryForObject("insert into trip (route_id, vehicle_id, driver_id, business_date, direction, "
                + "status, started_at, planned_start_time) values (?, ?, ?, ?, ?, ?, ?, ?) returning id", Long.class,
                routeId, vehicleId, driverId, date, direction, status, started, planned);
    }

    private void event(long tripId, long studentId, String type, User by) {
        jdbc.update("insert into attendance_event (trip_id, student_id, event_type, recorded_at, recorded_by_user_id) "
                + "values (?, ?, ?, now(), ?)", tripId, studentId, type, by.getId());
    }

    private void voidedEvent(long tripId, long studentId, String type, User by) {
        jdbc.update("insert into attendance_event (trip_id, student_id, event_type, recorded_at, recorded_by_user_id, "
                + "voided_at) values (?, ?, ?, now(), ?, now())", tripId, studentId, type, by.getId());
    }

    /** Eski tip düzeltme satırı ({@code is_correction = TRUE}) — güncel durumda SAYILMAZ. */
    private void legacyCorrectionEvent(long tripId, long studentId, String type, User by) {
        jdbc.update("insert into attendance_event (trip_id, student_id, event_type, recorded_at, recorded_by_user_id, "
                + "is_correction) values (?, ?, ?, now(), ?, true)", tripId, studentId, type, by.getId());
    }

    /** Onaylanan düzeltme talebinin yazdığı satır: {@code is_correction = FALSE} + {@code created_by_correction_id}. */
    private void correctionCreatedEvent(long tripId, long studentId, String type, User by) {
        long requestId = jdbc.queryForObject("insert into attendance_correction_request (trip_id, student_id, kind, "
                + "source_status, requested_status, reason, status, requested_by_user_id, decided_by_user_id, "
                + "decided_at, applied_status) values (?, ?, 'CORRECTION', 'ABSENT', 'BOARDED', 'test', 'APPROVED', "
                + "?, ?, now(), 'BOARDED') returning id", Long.class, tripId, studentId, by.getId(), by.getId());
        jdbc.update("insert into attendance_event (trip_id, student_id, event_type, recorded_at, recorded_by_user_id, "
                + "created_by_correction_id) values (?, ?, ?, now(), ?, ?)", tripId, studentId, type, by.getId(),
                requestId);
    }

    private long contract(long studentId) {
        return jdbc.queryForObject("insert into contract (student_id, monthly_fee, start_date) values (?, 1000, ?) "
                + "returning id", Long.class, studentId, LocalDate.of(2093, 1, 1));
    }

    private void charge(long studentId, String period, String amount) {
        jdbc.update("insert into monthly_charge (student_id, contract_id, period, amount) values (?, ?, ?, ?::numeric)",
                studentId, contract(studentId), period, amount);
    }

    /** {@code createdAtLocal} Europe/Istanbul yerel saatidir (ödeme tarihi = {@code created_at}). */
    private void payment(long studentId, String amount, String method, String status, LocalDateTime createdAtLocal,
            User by) {
        jdbc.update("insert into payment (student_id, amount, method, status, created_by_user_id, created_at) "
                + "values (?, ?::numeric, ?, ?, ?, ?)", studentId, amount, method, status, by.getId(),
                createdAtLocal.atZone(ISTANBUL).toOffsetDateTime());
    }

    // ------------------------------------------------------------------------------------------------
    // HTTP yardımcıları
    // ------------------------------------------------------------------------------------------------

    private ResponseEntity<String> get(String url, HttpHeaders headers) {
        return restTemplate().exchange(url, HttpMethod.GET, new HttpEntity<>(headers), String.class);
    }

    private JsonNode getJson(String url, User user) {
        ResponseEntity<String> response = get(url, auth(user));
        assertThat(response.getStatusCode()).as(url + " → " + response.getBody()).isEqualTo(HttpStatus.OK);
        return objectMapper.readTree(response.getBody());
    }

    private ResponseEntity<byte[]> getBytes(String url, User user) {
        return restTemplate().exchange(url, HttpMethod.GET, new HttpEntity<>(auth(user)), byte[].class);
    }

    private static List<String> csvLines(byte[] body) {
        assertThat(body.length).isGreaterThan(3);
        assertThat(new byte[] {body[0], body[1], body[2]})
                .as("UTF-8 BOM").containsExactly((byte) 0xEF, (byte) 0xBB, (byte) 0xBF);
        String text = new String(body, 3, body.length - 3, StandardCharsets.UTF_8);
        assertThat(text).as("CRLF ile biter").endsWith("\r\n");
        assertThat(text.replace("\r\n", "")).as("yalın LF/CR yok").doesNotContain("\n").doesNotContain("\r");
        List<String> lines = new ArrayList<>(List.of(text.split("\r\n", -1)));
        lines.remove(lines.size() - 1); // son CRLF'den sonraki boş parça
        return lines;
    }

    private static JsonNode rowOf(JsonNode rows, String field, long id) {
        for (JsonNode row : rows) {
            if (row.get(field).asLong() == id) {
                return row;
            }
        }
        return null;
    }

    private static List<Long> ids(JsonNode rows, String field) {
        List<Long> result = new ArrayList<>();
        rows.forEach(row -> result.add(row.get(field).asLong()));
        return result;
    }

    // ------------------------------------------------------------------------------------------------
    // Devam (attendance) — 2093-01
    // ------------------------------------------------------------------------------------------------

    private record AttendanceFixture(long schoolA, long schoolB, long r1, long r2, long r3, long s1, long s2,
            long s3, long s4, long s5, String u) {
    }

    private AttendanceFixture attendanceFixture(User admin, int y) {
        String u = uid();
        long schoolA = school("Devam Okulu A " + u);
        long schoolB = school("Devam Okulu B " + u);
        long r1 = route("DR1 " + u, "MORNING", true);
        long r2 = route("DR2 " + u, "AFTERNOON", true);
        long r3 = route("DR3 " + u, "MORNING", true);
        long s1 = student("Cemre " + u, schoolA, "Devam Okulu A " + u);
        long s2 = student("Burcu " + u, schoolA, "Devam Okulu A " + u);
        long s3 = student("Deniz " + u, schoolB, "Devam Okulu B " + u);
        long s4 = student("Ayla " + u, schoolB, "Devam Okulu B " + u);
        long s5 = student("Emre " + u, schoolA, "Devam Okulu A " + u);

        assign(s1, r1, "MORNING", LocalDate.of(y - 1, 12, 1), null);
        assign(s1, r2, "AFTERNOON", LocalDate.of(y - 1, 12, 1), null);
        assign(s2, r1, "MORNING", LocalDate.of(y, 1, 6), null);          // T1 (01-05) yolcu listesinde değil
        assign(s3, r1, "MORNING", LocalDate.of(y - 1, 12, 1), LocalDate.of(y, 1, 5)); // T2 (01-07) değil
        assign(s4, r2, "AFTERNOON", LocalDate.of(y - 1, 12, 1), null);
        assign(s5, r3, "MORNING", LocalDate.of(y - 1, 12, 1), null);          // R3'te hiç gerçekleşen sefer yok

        long v = vehicle(20);
        long d = driver("Devam Şoför " + u);
        LocalDate d05 = LocalDate.of(y, 1, 5);
        LocalDate d07 = LocalDate.of(y, 1, 7);
        long t1 = trip(r1, "MORNING", v, d, d05, LocalTime.of(7, 0), d05.atTime(7, 1), "COMPLETED");
        long t2 = trip(r1, "MORNING", v, d, d07, LocalTime.of(7, 0), d07.atTime(7, 2), "IN_PROGRESS");
        long t3 = trip(r1, "MORNING", v, d, LocalDate.of(y, 1, 8), LocalTime.of(7, 0), null, "CANCELLED");
        long t4 = trip(r2, "AFTERNOON", v, d, d05, LocalTime.of(16, 0), d05.atTime(16, 0), "COMPLETED");
        long t5 = trip(r1, "MORNING", v, d, LocalDate.of(y, 2, 1), LocalTime.of(7, 0),
                LocalDate.of(y, 2, 1).atTime(7, 0), "COMPLETED");                // aralık dışı
        long t6 = trip(r3, "MORNING", v, d, LocalDate.of(y, 1, 10), LocalTime.of(7, 0), null, "COMPLETED");
        long t7 = trip(r3, "MORNING", v, d, LocalDate.of(y, 1, 11), LocalTime.of(7, 0), null, "PLANNED");
        long t8 = trip(r3, "MORNING", v, d, LocalDate.of(y, 1, 12), LocalTime.of(7, 0),
                LocalDate.of(y, 1, 12).atTime(7, 0), "CANCELLED");                // başlamış ama iptal

        // T1: S1 bindi+indi, S3 gelmedi; S2 yolcu listesinde değil (kaydı olsa da devam raporuna girmez).
        event(t1, s1, "BOARDING", admin);
        event(t1, s1, "DROPOFF", admin);
        event(t1, s3, "ABSENCE", admin);
        event(t1, s2, "BOARDING", admin);
        // T2: S1'in devamsızlığı geçersiz sayıldı, düzeltmeyle biniş yazıldı → bindi.
        voidedEvent(t2, s1, "ABSENCE", admin);
        correctionCreatedEvent(t2, s1, "BOARDING", admin);
        // T2: S2 için yalnız eski tip düzeltme satırı → kayıt yok.
        legacyCorrectionEvent(t2, s2, "ABSENCE", admin);
        // T3 iptal: kaydı olsa da sayılmaz.
        event(t3, s1, "ABSENCE", admin);
        // T4 (R2): S1 gelmedi, S4 bindi.
        event(t4, s1, "ABSENCE", admin);
        event(t4, s4, "BOARDING", admin);
        // T5 aralık dışı; T6/T7/T8 gerçekleşmemiş.
        event(t5, s1, "ABSENCE", admin);
        event(t6, s5, "ABSENCE", admin);
        event(t8, s5, "ABSENCE", admin);
        assertThat(t7).isPositive();
        return new AttendanceFixture(schoolA, schoolB, r1, r2, r3, s1, s2, s3, s4, s5, u);
    }

    @Test
    void attendance_exactCountsOrderingAndVoidedCorrectionRule() {
        User admin = admin();
        AttendanceFixture f = attendanceFixture(admin, 2093);

        JsonNode body = getJson("/api/reports/attendance?from=2093-01-01&to=2093-01-31", admin);

        assertThat(body.get("from").asString()).isEqualTo("2093-01-01");
        assertThat(body.get("to").asString()).isEqualTo("2093-01-31");
        JsonNode totals = body.get("totals");
        assertThat(totals.get("students").asLong()).isEqualTo(4);
        assertThat(totals.get("trips").asLong()).isEqualTo(6);
        assertThat(totals.get("boarded").asLong()).isEqualTo(3);
        assertThat(totals.get("absent").asLong()).isEqualTo(2);
        assertThat(totals.get("noRecord").asLong()).isEqualTo(1);
        assertThat(totals.get("attendanceRate").isNumber()).isTrue();
        assertThat(totals.get("attendanceRate").doubleValue()).isEqualTo(0.5);

        JsonNode rows = body.get("rows");
        // absenceRate azalan (S3 1.0, S1 0.3333), eşitlikte absent azalan, sonra ad (Ayla < Burcu).
        assertThat(ids(rows, "studentId")).containsExactly(f.s3, f.s1, f.s4, f.s2);
        assertThat(rowOf(rows, "studentId", f.s5)).as("hiç gerçekleşen sefere girmemiş öğrenci listelenmez").isNull();

        JsonNode s1 = rowOf(rows, "studentId", f.s1);
        assertThat(s1.get("fullName").asString()).isEqualTo("Cemre " + f.u);
        assertThat(s1.get("schoolName").asString()).isEqualTo("Devam Okulu A " + f.u);
        assertThat(s1.get("routeNames").size()).isEqualTo(2);
        assertThat(s1.get("routeNames").get(0).asString()).isEqualTo("DR1 " + f.u);
        assertThat(s1.get("routeNames").get(1).asString()).isEqualTo("DR2 " + f.u);
        assertThat(s1.get("trips").asLong()).isEqualTo(3);
        assertThat(s1.get("boarded").asLong()).as("T1 iniş + T2 düzeltmeyle biniş").isEqualTo(2);
        assertThat(s1.get("absent").asLong()).as("voided devamsızlık sayılmaz").isEqualTo(1);
        assertThat(s1.get("noRecord").asLong()).isZero();
        assertThat(s1.get("absenceRate").doubleValue()).isEqualTo(0.3333);

        JsonNode s2 = rowOf(rows, "studentId", f.s2);
        assertThat(s2.get("trips").asLong()).as("T1'de yolcu listesinde değil").isEqualTo(1);
        assertThat(s2.get("boarded").asLong()).isZero();
        assertThat(s2.get("absent").asLong()).as("is_correction=TRUE satırı sayılmaz").isZero();
        assertThat(s2.get("noRecord").asLong()).isEqualTo(1);
        assertThat(s2.get("absenceRate").doubleValue()).isEqualTo(0.0);

        JsonNode s3 = rowOf(rows, "studentId", f.s3);
        assertThat(s3.get("trips").asLong()).as("valid_to 01-05 → T2'de yok").isEqualTo(1);
        assertThat(s3.get("absent").asLong()).isEqualTo(1);
        assertThat(s3.get("absenceRate").doubleValue()).isEqualTo(1.0);
        assertThat(s3.get("schoolName").asString()).isEqualTo("Devam Okulu B " + f.u);

        JsonNode s4 = rowOf(rows, "studentId", f.s4);
        assertThat(s4.get("trips").asLong()).isEqualTo(1);
        assertThat(s4.get("boarded").asLong()).isEqualTo(1);
        assertThat(s4.get("routeNames").size()).isEqualTo(1);
    }

    @Test
    void attendance_filters_schoolRouteSingleDayAndUnknownIds() {
        User admin = admin();
        AttendanceFixture f = attendanceFixture(admin, 2095);
        String base = "/api/reports/attendance?from=2095-01-01&to=2095-01-31";

        JsonNode schoolA = getJson(base + "&schoolId=" + f.schoolA, admin);
        assertThat(ids(schoolA.get("rows"), "studentId")).containsExactly(f.s1, f.s2);
        assertThat(schoolA.get("totals").get("students").asLong()).isEqualTo(2);
        assertThat(schoolA.get("totals").get("trips").asLong()).isEqualTo(4);

        JsonNode schoolB = getJson(base + "&schoolId=" + f.schoolB, admin);
        assertThat(ids(schoolB.get("rows"), "studentId")).containsExactly(f.s3, f.s4);

        JsonNode r2 = getJson(base + "&routeId=" + f.r2, admin);
        assertThat(ids(r2.get("rows"), "studentId")).containsExactly(f.s1, f.s4);
        JsonNode s1OnR2 = rowOf(r2.get("rows"), "studentId", f.s1);
        assertThat(s1OnR2.get("trips").asLong()).isEqualTo(1);
        assertThat(s1OnR2.get("absent").asLong()).isEqualTo(1);
        assertThat(s1OnR2.get("routeNames").size()).isEqualTo(1);
        assertThat(s1OnR2.get("routeNames").get(0).asString()).isEqualTo("DR2 " + f.u);
        assertThat(r2.get("totals").get("trips").asLong()).isEqualTo(2);

        JsonNode combined = getJson(base + "&routeId=" + f.r1 + "&schoolId=" + f.schoolB, admin);
        assertThat(ids(combined.get("rows"), "studentId")).containsExactly(f.s3);

        JsonNode singleDay = getJson("/api/reports/attendance?from=2095-01-05&to=2095-01-05", admin);
        assertThat(ids(singleDay.get("rows"), "studentId")).containsExactly(f.s3, f.s1, f.s4);
        JsonNode s1Day = rowOf(singleDay.get("rows"), "studentId", f.s1);
        assertThat(s1Day.get("trips").asLong()).isEqualTo(2);
        assertThat(s1Day.get("boarded").asLong()).isEqualTo(1);
        assertThat(s1Day.get("absent").asLong()).isEqualTo(1);
        assertThat(s1Day.get("absenceRate").doubleValue()).isEqualTo(0.5);

        for (String unknown : List.of("&schoolId=999999999", "&routeId=999999999")) {
            JsonNode empty = getJson(base + unknown, admin);
            assertThat(empty.get("rows").size()).as(unknown).isZero();
            assertThat(empty.get("totals").get("students").asLong()).isZero();
            assertThat(empty.get("totals").get("trips").asLong()).isZero();
            assertThat(empty.get("totals").get("attendanceRate").doubleValue()).isEqualTo(0.0);
        }
        // Yalnız gerçekleşmemiş seferleri olan güzergâh → boş.
        assertThat(getJson(base + "&routeId=" + f.r3, admin).get("rows").size()).isZero();
    }

    @Test
    void attendance_statusPriority_dropoffBeatsAbsence_absenceBeatsBoarding() {
        User admin = admin();
        String u = uid();
        long r = route("Öncelik " + u, "MORNING", true);
        long a = student("Ali " + u, null, null);
        long b = student("Berk " + u, null, null);
        assign(a, r, "MORNING", LocalDate.of(2093, 3, 1), null);
        assign(b, r, "MORNING", LocalDate.of(2093, 3, 1), null);
        LocalDate day = LocalDate.of(2093, 3, 10);
        long t = trip(r, "MORNING", vehicle(10), driver("Öncelik Şoför " + u), day, LocalTime.of(7, 0),
                day.atTime(7, 0), "COMPLETED");
        event(t, a, "BOARDING", admin);
        event(t, a, "DROPOFF", admin);
        event(t, a, "ABSENCE", admin);
        event(t, b, "BOARDING", admin);
        event(t, b, "ABSENCE", admin);

        JsonNode rows = getJson("/api/reports/attendance?from=2093-03-01&to=2093-03-31&routeId=" + r, admin)
                .get("rows");
        assertThat(rowOf(rows, "studentId", a).get("boarded").asLong()).as("iniş > devamsızlık").isEqualTo(1);
        assertThat(rowOf(rows, "studentId", b).get("absent").asLong()).as("devamsızlık > biniş").isEqualTo(1);
        assertThat(rowOf(rows, "studentId", a).get("schoolName").isNull()).isTrue();
    }

    // ------------------------------------------------------------------------------------------------
    // Dakiklik (punctuality) — 2093-04
    // ------------------------------------------------------------------------------------------------

    private record PunctualityFixture(long p1, long p2, long d1, long d2, long a, long b, long c, long d, long e,
            long f, long g, long h, long i, String u) {
    }

    private PunctualityFixture punctualityFixture(int y) {
        String u = uid();
        long p1 = route("PA " + u, "MORNING", true);
        long p2 = route("PB " + u, "AFTERNOON", true);
        long d1 = driver("Ahmet " + u);
        long d2 = driver("Burak " + u);
        long v = vehicle(16);
        LocalDate d01 = LocalDate.of(y, 4, 1);
        LocalDate d02 = LocalDate.of(y, 4, 2);
        LocalDate d03 = LocalDate.of(y, 4, 3);
        LocalDate d04 = LocalDate.of(y, 4, 4);
        LocalDate d05 = LocalDate.of(y, 4, 5);
        LocalDate d30 = LocalDate.of(y, 4, 30);
        // a: +2 dk (130 sn → 2), zamanında
        long a = trip(p1, "MORNING", v, d1, d01, LocalTime.of(7, 30), d01.atTime(7, 32, 10), "COMPLETED");
        // b: 329,9 sn → saniye altı kırpılır → 329 sn → 5 dk → zamanında (sınır)
        long b = trip(p1, "MORNING", v, d2, d02, LocalTime.of(8, 0), d02.atTime(8, 5, 29, 900_000_000),
                "IN_PROGRESS");
        // c: 331 sn → 5,52 → 6 dk → geç
        long c = trip(p2, "AFTERNOON", v, d1, d02, LocalTime.of(7, 30), d02.atTime(7, 35, 31), "COMPLETED");
        // d: erken çıkış −3 dk → zamanında
        long d = trip(p2, "AFTERNOON", v, d2, d03, LocalTime.of(7, 30), d03.atTime(7, 27), "COMPLETED");
        // e: iptal
        long e = trip(p1, "MORNING", v, d1, d03, LocalTime.of(7, 0), null, "CANCELLED");
        // f: planlandı (başlamadı)
        long f = trip(p1, "MORNING", v, d1, d04, LocalTime.of(7, 0), null, "PLANNED");
        // g: planlanan saat yok, gerçekleşti → gecikme null
        long g = trip(p2, "AFTERNOON", v, d2, d04, null, d04.atTime(9, 0), "COMPLETED");
        // h: başlamış ama iptal → gerçekleşen değil, geç sayılmaz
        long h = trip(p1, "MORNING", v, d2, d05, LocalTime.of(7, 0), d05.atTime(7, 20), "CANCELLED");
        // i: ayın son günü, +40 dk → geç
        long i = trip(p1, "MORNING", v, d1, d30, LocalTime.of(7, 0), d30.atTime(7, 40), "COMPLETED");
        // aralık dışı
        trip(p1, "MORNING", v, d1, LocalDate.of(y, 5, 1), LocalTime.of(7, 0),
                LocalDate.of(y, 5, 1).atTime(9, 0), "COMPLETED");
        return new PunctualityFixture(p1, p2, d1, d2, a, b, c, d, e, f, g, h, i, u);
    }

    @Test
    void punctuality_summaryBreakdownsTripRowsAndOrdering() {
        User admin = admin();
        PunctualityFixture f = punctualityFixture(2093);

        JsonNode body = getJson("/api/reports/punctuality?from=2093-04-01&to=2093-04-30", admin);

        JsonNode summary = body.get("summary");
        assertThat(summary.get("totalTrips").asLong()).isEqualTo(9);
        assertThat(summary.get("startedCount").asLong()).isEqualTo(6);
        assertThat(summary.get("cancelledCount").asLong()).isEqualTo(2);
        assertThat(summary.get("notStartedCount").asLong()).isEqualTo(1);
        assertThat(summary.get("onTimeCount").asLong()).isEqualTo(3);
        assertThat(summary.get("lateCount").asLong()).isEqualTo(2);
        assertThat(summary.get("avgDelayMinutes").doubleValue()).as("(2+5+6-3+40)/5").isEqualTo(10.0);
        assertThat(body.get("truncated").isBoolean()).isTrue();
        assertThat(body.get("truncated").booleanValue()).isFalse();

        JsonNode byRoute = body.get("byRoute");
        assertThat(ids(byRoute, "routeId")).containsExactly(f.p1, f.p2); // ada göre: PA < PB
        JsonNode p1 = byRoute.get(0);
        assertThat(p1.get("routeName").asString()).isEqualTo("PA " + f.u);
        assertThat(p1.get("trips").asLong()).isEqualTo(6);
        assertThat(p1.get("started").asLong()).isEqualTo(3);
        assertThat(p1.get("cancelled").asLong()).isEqualTo(2);
        assertThat(p1.get("onTime").asLong()).isEqualTo(2);
        assertThat(p1.get("late").asLong()).isEqualTo(1);
        assertThat(p1.get("avgDelayMinutes").doubleValue()).as("(2+5+40)/3 = 15.67").isEqualTo(15.7);
        JsonNode p2 = byRoute.get(1);
        assertThat(p2.get("trips").asLong()).isEqualTo(3);
        assertThat(p2.get("started").asLong()).isEqualTo(3);
        assertThat(p2.get("cancelled").asLong()).isZero();
        assertThat(p2.get("onTime").asLong()).isEqualTo(1);
        assertThat(p2.get("late").asLong()).isEqualTo(1);
        assertThat(p2.get("avgDelayMinutes").doubleValue()).isEqualTo(1.5);

        JsonNode byDriver = body.get("byDriver");
        assertThat(ids(byDriver, "driverId")).containsExactly(f.d1, f.d2); // Ahmet < Burak
        JsonNode d1 = byDriver.get(0);
        assertThat(d1.get("driverName").asString()).isEqualTo("Ahmet " + f.u);
        assertThat(d1.get("trips").asLong()).isEqualTo(5);
        assertThat(d1.get("started").asLong()).isEqualTo(3);
        assertThat(d1.get("cancelled").asLong()).isEqualTo(1);
        assertThat(d1.get("onTime").asLong()).isEqualTo(1);
        assertThat(d1.get("late").asLong()).isEqualTo(2);
        assertThat(d1.get("avgDelayMinutes").doubleValue()).isEqualTo(16.0);
        JsonNode d2 = byDriver.get(1);
        assertThat(d2.get("trips").asLong()).isEqualTo(4);
        assertThat(d2.get("started").asLong()).isEqualTo(3);
        assertThat(d2.get("cancelled").asLong()).isEqualTo(1);
        assertThat(d2.get("onTime").asLong()).isEqualTo(2);
        assertThat(d2.get("late").asLong()).isZero();
        assertThat(d2.get("avgDelayMinutes").doubleValue()).isEqualTo(1.0);

        JsonNode trips = body.get("trips");
        assertThat(ids(trips, "tripId")).as("tarih + planlanan saat (boş en sonda)")
                .containsExactly(f.a, f.c, f.b, f.e, f.d, f.f, f.g, f.h, f.i);
        JsonNode a = rowOf(trips, "tripId", f.a);
        assertThat(a.get("businessDate").asString()).isEqualTo("2093-04-01");
        assertThat(a.get("routeName").asString()).isEqualTo("PA " + f.u);
        assertThat(a.get("direction").asString()).isEqualTo("MORNING");
        assertThat(a.get("driverName").asString()).isEqualTo("Ahmet " + f.u);
        assertThat(a.get("plannedStartTime").asString()).isEqualTo("07:30");
        assertThat(a.get("startedTime").asString()).isEqualTo("07:32");
        assertThat(a.get("delayMinutes").asInt()).isEqualTo(2);
        assertThat(a.get("status").asString()).isEqualTo("COMPLETED");
        assertThat(rowOf(trips, "tripId", f.b).get("delayMinutes").asInt()).isEqualTo(5);
        assertThat(rowOf(trips, "tripId", f.b).get("startedTime").asString()).isEqualTo("08:05");
        assertThat(rowOf(trips, "tripId", f.c).get("delayMinutes").asInt()).isEqualTo(6);
        assertThat(rowOf(trips, "tripId", f.c).get("direction").asString()).isEqualTo("AFTERNOON");
        assertThat(rowOf(trips, "tripId", f.d).get("delayMinutes").asInt()).isEqualTo(-3);
        JsonNode e = rowOf(trips, "tripId", f.e);
        assertThat(e.get("startedTime").isNull()).isTrue();
        assertThat(e.get("delayMinutes").isNull()).isTrue();
        assertThat(e.get("status").asString()).isEqualTo("CANCELLED");
        JsonNode g = rowOf(trips, "tripId", f.g);
        assertThat(g.get("plannedStartTime").isNull()).isTrue();
        assertThat(g.get("startedTime").asString()).isEqualTo("09:00");
        assertThat(g.get("delayMinutes").isNull()).isTrue();
        assertThat(rowOf(trips, "tripId", f.i).get("delayMinutes").asInt()).isEqualTo(40);
    }

    @Test
    void punctuality_filters_routeDriverCombinedUnknown() {
        User admin = admin();
        PunctualityFixture f = punctualityFixture(2095);
        String base = "/api/reports/punctuality?from=2095-04-01&to=2095-04-30";

        JsonNode byP2 = getJson(base + "&routeId=" + f.p2, admin);
        assertThat(byP2.get("summary").get("totalTrips").asLong()).isEqualTo(3);
        assertThat(ids(byP2.get("trips"), "tripId")).containsExactly(f.c, f.d, f.g);
        assertThat(ids(byP2.get("byRoute"), "routeId")).containsExactly(f.p2);

        JsonNode byD2 = getJson(base + "&driverId=" + f.d2, admin);
        assertThat(ids(byD2.get("trips"), "tripId")).containsExactly(f.b, f.d, f.g, f.h);
        assertThat(ids(byD2.get("byDriver"), "driverId")).containsExactly(f.d2);
        assertThat(byD2.get("summary").get("avgDelayMinutes").doubleValue()).isEqualTo(1.0);

        JsonNode combined = getJson(base + "&routeId=" + f.p1 + "&driverId=" + f.d2, admin);
        assertThat(ids(combined.get("trips"), "tripId")).containsExactly(f.b, f.h);
        assertThat(combined.get("summary").get("cancelledCount").asLong()).isEqualTo(1);

        for (String unknown : List.of("&routeId=999999999", "&driverId=999999999")) {
            JsonNode empty = getJson(base + unknown, admin);
            assertThat(empty.get("summary").get("totalTrips").asLong()).as(unknown).isZero();
            assertThat(empty.get("summary").get("avgDelayMinutes").isNull()).isTrue();
            assertThat(empty.get("byRoute").size()).isZero();
            assertThat(empty.get("byDriver").size()).isZero();
            assertThat(empty.get("trips").size()).isZero();
            assertThat(empty.get("truncated").booleanValue()).isFalse();
        }
    }

    @Test
    void punctuality_tripListCappedAt2000_withTruncatedFlag_summaryCountsAll() {
        User admin = admin();
        String u = uid();
        long r = route("Kesme " + u, "MORNING", true);
        long v = vehicle(16);
        long d = driver("Kesme Şoför " + u);
        // 2001 sefer tek SQL ile (2094-03, 28 gün × ~72 sefer), hepsi PLANNED.
        jdbc.update("insert into trip (route_id, vehicle_id, driver_id, business_date, direction, status, "
                + "planned_start_time) select ?, ?, ?, DATE '2094-03-01' + (g % 28), 'MORNING', 'PLANNED', "
                + "TIME '06:00' + (g / 28) * INTERVAL '1 minute' from generate_series(0, 2000) g", r, v, d);

        JsonNode body = getJson("/api/reports/punctuality?from=2094-03-01&to=2094-03-31", admin);
        assertThat(body.get("summary").get("totalTrips").asLong()).isEqualTo(2001);
        assertThat(body.get("summary").get("notStartedCount").asLong()).isEqualTo(2001);
        assertThat(body.get("trips").size()).isEqualTo(2000);
        assertThat(body.get("truncated").booleanValue()).isTrue();
        JsonNode trips = body.get("trips");
        String previous = "";
        for (JsonNode trip : trips) {
            String key = trip.get("businessDate").asString() + " " + trip.get("plannedStartTime").asString();
            assertThat(key).isGreaterThanOrEqualTo(previous);
            previous = key;
        }
        assertThat(trips.get(1999).get("businessDate").asString()).as("son gün kesilir").isEqualTo("2094-03-28");
    }

    /**
     * Sprint 13 B3: started_at'i olmayan IN_PROGRESS/COMPLETED sefer (tutarsız veri) "başlamış" sayılmaz; özet
     * satır toplamıdır ve totalTrips = startedCount + cancelledCount + notStartedCount tutar (eskiden notStarted yalnız
     * PLANNED'ı sayıyordu → toplam tutmuyordu).
     */
    @Test
    void punctuality_inProgressOrCompletedWithoutStartedAt_summaryAddsUp() {
        User admin = admin();
        String u = uid();
        long r = route("Tutarsız " + u, "MORNING", true);
        long v = vehicle(16);
        long d = driver("Tutarsız Şoför " + u);
        LocalDate day = LocalDate.of(2097, 4, 7);
        trip(r, "MORNING", v, d, day, LocalTime.of(7, 0), null, "IN_PROGRESS"); // started_at yok
        trip(r, "MORNING", v, d, day.plusDays(1), LocalTime.of(7, 0), null, "COMPLETED"); // started_at yok
        trip(r, "MORNING", v, d, day.plusDays(2), LocalTime.of(7, 0), day.plusDays(2).atTime(7, 2), "COMPLETED");
        trip(r, "MORNING", v, d, day.plusDays(3), LocalTime.of(7, 0), null, "PLANNED");
        trip(r, "MORNING", v, d, day.plusDays(4), LocalTime.of(7, 0), null, "CANCELLED");

        JsonNode body = getJson("/api/reports/punctuality?from=2097-04-01&to=2097-04-30&routeId=" + r, admin);
        JsonNode summary = body.get("summary");
        long total = summary.get("totalTrips").asLong();
        long started = summary.get("startedCount").asLong();
        long cancelled = summary.get("cancelledCount").asLong();
        long notStarted = summary.get("notStartedCount").asLong();
        assertThat(total).isEqualTo(5);
        assertThat(started).isEqualTo(1);
        assertThat(cancelled).isEqualTo(1);
        assertThat(notStarted).as("PLANNED + started_at'siz IN_PROGRESS/COMPLETED").isEqualTo(3);
        assertThat(total).isEqualTo(started + cancelled + notStarted);
        assertThat(summary.get("onTimeCount").asLong()).isEqualTo(1);
        assertThat(summary.get("lateCount").asLong()).isZero();
        assertThat(summary.get("avgDelayMinutes").doubleValue()).isEqualTo(2.0);

        // Özet = Σ byRoute = Σ byDriver.
        JsonNode route = body.get("byRoute").get(0);
        assertThat(route.get("trips").asLong()).isEqualTo(total);
        assertThat(route.get("started").asLong()).isEqualTo(started);
        assertThat(route.get("cancelled").asLong()).isEqualTo(cancelled);
        JsonNode driver = body.get("byDriver").get(0);
        assertThat(driver.get("trips").asLong()).isEqualTo(total);
        assertThat(driver.get("started").asLong()).isEqualTo(started);
        assertThat(body.get("trips").size()).isEqualTo(5);
    }

    @Test
    void punctuality_summaryEqualsSumOfRouteRows_andTotalsAddUp_onStandardFixture() {
        User admin = admin();
        punctualityFixture(2098);
        JsonNode body = getJson("/api/reports/punctuality?from=2098-04-01&to=2098-04-30", admin);
        JsonNode summary = body.get("summary");
        long trips = 0;
        long started = 0;
        long cancelled = 0;
        long onTime = 0;
        long late = 0;
        for (JsonNode row : body.get("byRoute")) {
            trips += row.get("trips").asLong();
            started += row.get("started").asLong();
            cancelled += row.get("cancelled").asLong();
            onTime += row.get("onTime").asLong();
            late += row.get("late").asLong();
        }
        assertThat(summary.get("totalTrips").asLong()).isEqualTo(trips);
        assertThat(summary.get("startedCount").asLong()).isEqualTo(started);
        assertThat(summary.get("cancelledCount").asLong()).isEqualTo(cancelled);
        assertThat(summary.get("onTimeCount").asLong()).isEqualTo(onTime);
        assertThat(summary.get("lateCount").asLong()).isEqualTo(late);
        assertThat(summary.get("totalTrips").asLong()).isEqualTo(summary.get("startedCount").asLong()
                + summary.get("cancelledCount").asLong() + summary.get("notStartedCount").asLong());
    }

    // ------------------------------------------------------------------------------------------------
    // Doluluk (occupancy) — 2093-06
    // ------------------------------------------------------------------------------------------------

    private record OccupancyFixture(long o1, long o2, long o3, long o4, long o5, String u) {
    }

    private OccupancyFixture occupancyFixture(User admin) {
        String u = uid();
        long o1 = route("OB " + u, "MORNING", true);
        long o2 = route("OA " + u, "AFTERNOON", true);
        long o3 = route("OC " + u, "MORNING", true);
        long o4 = route("OD " + u, "MORNING", false);
        long o5 = route("OE " + u, "MORNING", true);
        long d = driver("Doluluk Şoför " + u);
        LocalDate to = LocalDate.of(2093, 6, 30);

        // O1: 30 Haziran'da 3 aktif atama (biri 06-29'da bitmiş, biri 07-01'de başlıyor → sayılmaz).
        long[] o1Students = new long[5];
        for (int k = 0; k < 5; k++) {
            o1Students[k] = student("Dol " + k + " " + u, null, null);
        }
        assign(o1Students[0], o1, "MORNING", LocalDate.of(2093, 5, 1), null);
        assign(o1Students[1], o1, "MORNING", LocalDate.of(2093, 5, 1), to);
        assign(o1Students[2], o1, "MORNING", to, null);
        assign(o1Students[3], o1, "MORNING", LocalDate.of(2093, 5, 1), LocalDate.of(2093, 6, 29));
        assign(o1Students[4], o1, "MORNING", LocalDate.of(2093, 7, 1), null);
        // O1 seferleri: aralıktaki en son sefer = 06-20 07:00 (iptal, kapasite 4); aynı gün saatsiz sefer (50)
        // NULLS LAST ile seçilmez; aralık dışı 07-05 (99) dikkate alınmaz.
        LocalDate d10 = LocalDate.of(2093, 6, 10);
        LocalDate d15 = LocalDate.of(2093, 6, 15);
        long t10 = trip(o1, "MORNING", vehicle(20), d, d10, LocalTime.of(7, 0), d10.atTime(7, 0), "COMPLETED");
        long t15 = trip(o1, "MORNING", vehicle(20), d, d15, LocalTime.of(7, 0), d15.atTime(7, 0), "IN_PROGRESS");
        long t20 = trip(o1, "MORNING", vehicle(4), d, LocalDate.of(2093, 6, 20), LocalTime.of(7, 0), null,
                "CANCELLED");
        trip(o1, "MORNING", vehicle(50), d, LocalDate.of(2093, 6, 20), null, null, "PLANNED");
        trip(o1, "MORNING", vehicle(99), d, LocalDate.of(2093, 7, 5), LocalTime.of(7, 0), null, "PLANNED");
        // t10: 2 binen (biniş; biniş+iniş), 1 gelmedi, 1 voided biniş → 2
        long extra = student("Dol yolcu listesi dışı " + u, null, null);
        event(t10, o1Students[0], "BOARDING", admin);
        event(t10, o1Students[1], "BOARDING", admin);
        event(t10, o1Students[1], "DROPOFF", admin);
        event(t10, o1Students[3], "ABSENCE", admin);
        voidedEvent(t10, o1Students[2], "BOARDING", admin);
        // t15: yolcu listesinde olmayan biri bindi → fiili yük sayılır → 1
        event(t15, extra, "BOARDING", admin);
        // iptal seferdeki biniş sayılmaz
        event(t20, o1Students[0], "BOARDING", admin);

        // O2: aralıkta sefer yok → güzergâhın en son seferi (2093-05-15, kapasite 2); 3 atama → %150.
        for (int k = 0; k < 3; k++) {
            assign(student("Dol2 " + k + " " + u, null, null), o2, "AFTERNOON", LocalDate.of(2093, 1, 1), null);
        }
        trip(o2, "AFTERNOON", vehicle(30), d, LocalDate.of(2093, 1, 20), LocalTime.of(16, 0), null, "PLANNED");
        trip(o2, "AFTERNOON", vehicle(2), d, LocalDate.of(2093, 5, 15), LocalTime.of(16, 0), null, "PLANNED");

        // O3: hiç sefer yok → kapasite/oran null.
        assign(student("Dol3 " + u, null, null), o3, "MORNING", LocalDate.of(2093, 1, 1), null);

        // O4: pasif → listelenmez.
        assign(student("Dol4 " + u, null, null), o4, "MORNING", LocalDate.of(2093, 1, 1), null);
        trip(o4, "MORNING", vehicle(10), d, LocalDate.of(2093, 6, 11), LocalTime.of(7, 0),
                LocalDate.of(2093, 6, 11).atTime(7, 0), "COMPLETED");

        // O5: 1 atama / kapasite 8 → 12,5 → HALF_UP 13.
        assign(student("Dol5 " + u, null, null), o5, "MORNING", LocalDate.of(2093, 1, 1), null);
        trip(o5, "MORNING", vehicle(8), d, LocalDate.of(2093, 6, 5), LocalTime.of(7, 0), null, "PLANNED");
        return new OccupancyFixture(o1, o2, o3, o4, o5, u);
    }

    @Test
    void occupancy_assignedCapacityFallbacksLoadBoardingAndOrdering() {
        User admin = admin();
        OccupancyFixture f = occupancyFixture(admin);

        JsonNode routes = getJson("/api/reports/occupancy?from=2093-06-01&to=2093-06-30", admin).get("routes");

        List<Long> mine = new ArrayList<>();
        for (Long id : ids(routes, "routeId")) {
            if (List.of(f.o1, f.o2, f.o3, f.o4, f.o5).contains(id)) {
                mine.add(id);
            }
        }
        assertThat(mine).as("loadPercent azalan, null en sonda; pasif güzergâh yok")
                .containsExactly(f.o2, f.o1, f.o5, f.o3);
        // Genel sıra: null loadPercent'ler en sonda.
        boolean seenNull = false;
        for (JsonNode row : routes) {
            if (row.get("loadPercent").isNull()) {
                seenNull = true;
            } else {
                assertThat(seenNull).as("null olmayan loadPercent null'dan sonra gelmemeli").isFalse();
            }
        }

        JsonNode o1 = rowOf(routes, "routeId", f.o1);
        assertThat(o1.get("routeName").asString()).isEqualTo("OB " + f.u);
        assertThat(o1.get("direction").asString()).isEqualTo("MORNING");
        assertThat(o1.get("assigned").asLong()).isEqualTo(3);
        assertThat(o1.get("capacity").asInt()).as("aralıktaki en son sefer (iptal dahil)").isEqualTo(4);
        assertThat(o1.get("loadPercent").asInt()).isEqualTo(75);
        assertThat(o1.get("trips").asLong()).isEqualTo(2);
        assertThat(o1.get("avgBoarded").doubleValue()).isEqualTo(1.5);
        assertThat(o1.get("maxBoarded").asInt()).isEqualTo(2);

        JsonNode o2 = rowOf(routes, "routeId", f.o2);
        assertThat(o2.get("direction").asString()).isEqualTo("AFTERNOON");
        assertThat(o2.get("assigned").asLong()).isEqualTo(3);
        assertThat(o2.get("capacity").asInt()).as("aralıkta sefer yok → en son sefer").isEqualTo(2);
        assertThat(o2.get("loadPercent").asInt()).as("100'ü aşabilir").isEqualTo(150);
        assertThat(o2.get("trips").asLong()).isZero();
        assertThat(o2.get("avgBoarded").isNull()).isTrue();
        assertThat(o2.get("maxBoarded").isNull()).isTrue();

        JsonNode o3 = rowOf(routes, "routeId", f.o3);
        assertThat(o3.get("assigned").asLong()).isEqualTo(1);
        assertThat(o3.get("capacity").isNull()).isTrue();
        assertThat(o3.get("loadPercent").isNull()).isTrue();

        JsonNode o5 = rowOf(routes, "routeId", f.o5);
        assertThat(o5.get("capacity").asInt()).isEqualTo(8);
        assertThat(o5.get("loadPercent").asInt()).as("12,5 → HALF_UP").isEqualTo(13);
        assertThat(o5.get("trips").asLong()).as("PLANNED sefer gerçekleşen değil").isZero();
    }

    @Test
    void occupancy_routeFilter_inactiveAndUnknownGiveEmpty() {
        User admin = admin();
        OccupancyFixture f = occupancyFixture(admin);
        String base = "/api/reports/occupancy?from=2093-06-01&to=2093-06-30";

        JsonNode only = getJson(base + "&routeId=" + f.o1, admin);
        assertThat(only.get("from").asString()).isEqualTo("2093-06-01");
        assertThat(ids(only.get("routes"), "routeId")).containsExactly(f.o1);
        assertThat(only.get("routes").get(0).get("loadPercent").asInt()).isEqualTo(75);

        assertThat(getJson(base + "&routeId=" + f.o4, admin).get("routes").size()).isZero();
        assertThat(getJson(base + "&routeId=999999999", admin).get("routes").size()).isZero();

        // assigned `to` tarihine göre: 06-29 → 06-29'da biten dahil, 06-30'da başlayan hariç → yine 3.
        JsonNode earlier = getJson("/api/reports/occupancy?from=2093-06-01&to=2093-06-29&routeId=" + f.o1, admin);
        assertThat(earlier.get("routes").get(0).get("assigned").asLong()).isEqualTo(3);
        // 2093-07-01..07-31: 3 aktif (0, 2, 4); aralıktaki en son sefer 07-05 (99).
        JsonNode july = getJson("/api/reports/occupancy?from=2093-07-01&to=2093-07-31&routeId=" + f.o1, admin);
        JsonNode row = july.get("routes").get(0);
        assertThat(row.get("assigned").asLong()).isEqualTo(3);
        assertThat(row.get("capacity").asInt()).isEqualTo(99);
        assertThat(row.get("loadPercent").asInt()).isEqualTo(3);
        assertThat(row.get("trips").asLong()).isZero();
    }

    /** Sprint 13 B2: pasif öğrencinin (is_active=false) geçerli ataması doluluk `assigned` sayısına girmez. */
    @Test
    void occupancy_assigned_excludesInactiveStudents() {
        User admin = admin();
        String u = uid();
        long r = route("Pasif Doluluk " + u, "MORNING", true);
        long d = driver("Pasif Doluluk Şoför " + u);
        LocalDate from = LocalDate.of(2096, 1, 1);
        long active1 = student("Aktif 1 " + u, null, null);
        long active2 = student("Aktif 2 " + u, null, null);
        long inactive = student("Pasif " + u, null, null);
        assign(active1, r, "MORNING", from, null);
        assign(active2, r, "MORNING", from, null);
        assign(inactive, r, "MORNING", from, null);
        trip(r, "MORNING", vehicle(4), d, LocalDate.of(2096, 6, 10), LocalTime.of(7, 0), null, "PLANNED");
        String url = "/api/reports/occupancy?from=2096-06-01&to=2096-06-30&routeId=" + r;

        JsonNode before = getJson(url, admin).get("routes").get(0);
        assertThat(before.get("assigned").asLong()).isEqualTo(3);
        assertThat(before.get("loadPercent").asInt()).isEqualTo(75);

        jdbc.update("update student set is_active = false where id = ?", inactive);
        JsonNode after = getJson(url, admin).get("routes").get(0);
        assertThat(after.get("assigned").asLong()).as("pasif öğrenci sayılmaz").isEqualTo(2);
        assertThat(after.get("capacity").asInt()).isEqualTo(4);
        assertThat(after.get("loadPercent").asInt()).isEqualTo(50);
    }

    // ------------------------------------------------------------------------------------------------
    // Aylık özet — 2093-08 (+ ödeme sınırları 2093-07-31 / 2093-09-01)
    // ------------------------------------------------------------------------------------------------

    @Test
    void monthlySummary_operationsFinanceIstanbulBoundaryAndTopAbsentees() {
        User admin = admin();
        String u = uid();
        long r = route("Aylık " + u, "MORNING", true);
        long v = vehicle(20);
        long d = driver("Aylık Şoför " + u);
        LocalDate d03 = LocalDate.of(2093, 8, 3);
        LocalDate d04 = LocalDate.of(2093, 8, 4);
        LocalDate d31 = LocalDate.of(2093, 8, 31);
        long m1 = trip(r, "MORNING", v, d, d03, LocalTime.of(7, 0), d03.atTime(7, 2), "COMPLETED");
        long m2 = trip(r, "MORNING", v, d, d04, LocalTime.of(7, 0), d04.atTime(7, 10), "IN_PROGRESS");
        trip(r, "MORNING", v, d, LocalDate.of(2093, 8, 5), LocalTime.of(7, 0), null, "CANCELLED");
        trip(r, "MORNING", v, d, LocalDate.of(2093, 8, 6), LocalTime.of(7, 0), null, "PLANNED");
        long m5 = trip(r, "MORNING", v, d, d31, LocalTime.of(7, 0), d31.atTime(7, 0), "COMPLETED");

        String[] names = {"Ahu", "Bora", "Ceren", "Derya", "Elif", "Fatma", "Gül"};
        long[] st = new long[names.length];
        for (int k = 0; k < names.length; k++) {
            st[k] = student(names[k] + " " + u, null, null);
            assign(st[k], r, "MORNING", LocalDate.of(2093, 7, 1), null);
        }
        // Ahu: 3/3 gelmedi; Bora: 2 gelmedi + 1 bindi; Ceren/Derya/Elif/Fatma: 1 gelmedi; Gül: hep bindi.
        event(m1, st[0], "ABSENCE", admin);
        event(m2, st[0], "ABSENCE", admin);
        event(m5, st[0], "ABSENCE", admin);
        event(m1, st[1], "ABSENCE", admin);
        event(m2, st[1], "ABSENCE", admin);
        event(m5, st[1], "BOARDING", admin);
        event(m1, st[2], "ABSENCE", admin);
        event(m2, st[2], "BOARDING", admin);
        event(m1, st[3], "ABSENCE", admin);
        event(m2, st[3], "BOARDING", admin);
        event(m5, st[3], "BOARDING", admin);
        event(m2, st[4], "ABSENCE", admin);
        event(m5, st[5], "ABSENCE", admin);
        event(m1, st[6], "BOARDING", admin);
        event(m2, st[6], "BOARDING", admin);
        event(m5, st[6], "DROPOFF", admin);

        charge(st[0], "2093-08", "1000.00");
        charge(st[1], "2093-08", "250.50");
        charge(st[2], "2093-09", "999.00"); // başka ay
        payment(st[0], "400.00", "CASH", "COMPLETED", LocalDateTime.of(2093, 8, 1, 0, 0), admin);
        payment(st[0], "100.25", "BANK_TRANSFER", "COMPLETED", LocalDateTime.of(2093, 8, 31, 23, 59, 59), admin);
        // İstanbul'da 1 Eylül 00:30 (UTC'de hâlâ 31 Ağustos 21:30) → Ağustos'a SAYILMAZ.
        payment(st[0], "50.00", "CASH", "COMPLETED", LocalDateTime.of(2093, 9, 1, 0, 30), admin);
        // İstanbul'da 31 Temmuz 23:30 → sayılmaz.
        payment(st[0], "70.00", "CASH", "COMPLETED", LocalDateTime.of(2093, 7, 31, 23, 30), admin);
        payment(st[0], "30.00", "CARD", "CANCELLED", LocalDateTime.of(2093, 8, 15, 12, 0), admin);

        ResponseEntity<String> raw = get("/api/reports/monthly-summary?month=2093-08", auth(admin));
        assertThat(raw.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode body = objectMapper.readTree(raw.getBody());
        JsonNode receivables = getJson("/api/reports/finance/receivables", admin);

        assertThat(body.get("month").asString()).isEqualTo("2093-08");
        JsonNode ops = body.get("operations");
        assertThat(ops.get("totalTrips").asLong()).isEqualTo(5);
        assertThat(ops.get("completed").asLong()).as("yalnız COMPLETED").isEqualTo(2);
        assertThat(ops.get("cancelled").asLong()).isEqualTo(1);
        assertThat(ops.get("onTime").asLong()).isEqualTo(2);
        assertThat(ops.get("late").asLong()).isEqualTo(1);
        assertThat(ops.get("avgDelayMinutes").doubleValue()).isEqualTo(4.0);
        assertThat(ops.get("boarded").asLong()).isEqualTo(7);
        assertThat(ops.get("absent").asLong()).isEqualTo(9);
        assertThat(ops.get("attendanceRate").isNumber()).isTrue();
        assertThat(ops.get("attendanceRate").doubleValue()).isEqualTo(0.3333);

        JsonNode fin = body.get("finance");
        assertThat(fin.get("charged").isString()).as("para değerleri metin").isTrue();
        assertThat(fin.get("charged").asString()).isEqualTo("1250.50");
        assertThat(fin.get("collected").asString()).isEqualTo("500.25");
        Map<String, String> byMethod = new HashMap<>();
        fin.get("byMethod").forEach(m -> byMethod.put(m.get("method").asString(), m.get("amount").asString()));
        assertThat(byMethod).containsExactlyInAnyOrderEntriesOf(Map.of("CASH", "400.00", "BANK_TRANSFER", "100.25"));
        assertThat(fin.get("receivableTotal").isString()).isTrue();
        assertThat(fin.get("receivableTotal").asString()).matches("-?\\d+\\.\\d{2}");
        assertThat(new java.math.BigDecimal(fin.get("receivableTotal").asString()))
                .as("§14 receivables ile aynı")
                .isEqualByComparingTo(new java.math.BigDecimal(receivables.get("totalReceivable").asString()));

        JsonNode top = body.get("topAbsentees");
        assertThat(ids(top, "studentId")).as("en çok 5, absent>0, absenceRate/absent/ad sırası")
                .containsExactly(st[0], st[1], st[2], st[3], st[4]);
        assertThat(top.get(0).get("absent").asLong()).isEqualTo(3);
        assertThat(top.get(0).get("absenceRate").doubleValue()).isEqualTo(1.0);
        assertThat(top.get(1).get("absenceRate").doubleValue()).isEqualTo(0.6667);
        assertThat(top.get(2).get("fullName").asString()).isEqualTo("Ceren " + u);
    }

    @Test
    void monthlySummary_emptyMonth_zerosAndNulls() {
        User admin = admin();
        JsonNode body = getJson("/api/reports/monthly-summary?month=2093-12", admin);
        assertThat(body.get("month").asString()).isEqualTo("2093-12");
        JsonNode ops = body.get("operations");
        assertThat(ops.get("totalTrips").asLong()).isZero();
        assertThat(ops.get("avgDelayMinutes").isNull()).isTrue();
        assertThat(ops.get("attendanceRate").doubleValue()).isEqualTo(0.0);
        assertThat(body.get("finance").get("charged").asString()).isEqualTo("0.00");
        assertThat(body.get("finance").get("collected").asString()).isEqualTo("0.00");
        assertThat(body.get("finance").get("byMethod").size()).isZero();
        assertThat(body.get("topAbsentees").size()).isZero();
    }

    // ------------------------------------------------------------------------------------------------
    // CSV — 2093-10 / 2093-11
    // ------------------------------------------------------------------------------------------------

    private static void assertCsvHeaders(ResponseEntity<byte[]> response, String fileName) {
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        MediaType type = response.getHeaders().getContentType();
        assertThat(type).isNotNull();
        assertThat(type.isCompatibleWith(MediaType.parseMediaType("text/csv"))).isTrue();
        assertThat(type.getCharset()).isEqualTo(StandardCharsets.UTF_8);
        String disposition = response.getHeaders().getFirst(HttpHeaders.CONTENT_DISPOSITION);
        assertThat(disposition).isEqualTo(
                "attachment; filename=\"" + fileName + "\"; filename*=UTF-8''" + fileName);
    }

    @Test
    void attendanceCsv_bytesHeaderQuotingInjectionAndDecimalComma() {
        User admin = admin();
        String u = uid();
        long school = school("Okul; A " + u);
        long ra = route("CA " + u, "MORNING", true);
        long rb = route("CB " + u, "AFTERNOON", true);
        long s = student("=HYPERLINK(\"x\") " + u, school, "Okul; A " + u);
        long minus = student("-Eksi " + u, null, null);
        assign(s, ra, "MORNING", LocalDate.of(2093, 9, 1), null);
        assign(s, rb, "AFTERNOON", LocalDate.of(2093, 9, 1), null);
        assign(minus, ra, "MORNING", LocalDate.of(2093, 9, 1), null);
        long v = vehicle(10);
        long d = driver("CSV Şoför " + u);
        LocalDate day = LocalDate.of(2093, 9, 6);
        long ta = trip(ra, "MORNING", v, d, day, LocalTime.of(7, 0), day.atTime(7, 0), "COMPLETED");
        long tb = trip(rb, "AFTERNOON", v, d, day, LocalTime.of(16, 0), day.atTime(16, 0), "COMPLETED");
        event(ta, s, "BOARDING", admin);
        event(tb, s, "ABSENCE", admin);
        event(ta, minus, "BOARDING", admin);

        ResponseEntity<byte[]> response = getBytes(
                "/api/reports/attendance?from=2093-09-01&to=2093-09-30&format=csv", admin);
        assertCsvHeaders(response, "rapor-devam-2093-09-01_2093-09-30.csv");
        List<String> lines = csvLines(response.getBody());
        assertThat(lines).containsExactly(
                "Öğrenci ID;Ad Soyad;Okul;Güzergâhlar;Sefer;Bindi;Gelmedi;Kayıt yok;Devamsızlık oranı",
                s + ";\"'=HYPERLINK(\"\"x\"\") " + u + "\";\"Okul; A " + u + "\";\"CA " + u + ", CB " + u + "\""
                        + ";2;1;1;0;0,5000",
                minus + ";'-Eksi " + u + ";;CA " + u + ";1;1;0;0;0,0000");

        // format büyük harf / boşluklu da CSV; json ve boş → JSON.
        assertThat(getBytes("/api/reports/attendance?from=2093-09-01&to=2093-09-30&format=CSV", admin)
                .getHeaders().getContentType().toString()).startsWith("text/csv");
        for (String fmt : List.of("json", "JSON", "")) {
            ResponseEntity<String> json = get("/api/reports/attendance?from=2093-09-01&to=2093-09-30&format=" + fmt,
                    auth(admin));
            assertThat(json.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(json.getHeaders().getContentType().isCompatibleWith(MediaType.APPLICATION_JSON))
                    .as("format=" + fmt).isTrue();
        }
    }

    @Test
    void punctualityCsv_labelsNegativeNumberWithoutPrefixAndEmptyCells() {
        User admin = admin();
        String u = uid();
        long ra = route("CP1 " + u, "MORNING", true);
        long rb = route("CP2 " + u, "AFTERNOON", true);
        long d = driver("+Şoför " + u);
        long v = vehicle(10);
        LocalDate d2 = LocalDate.of(2093, 10, 2);
        LocalDate d3 = LocalDate.of(2093, 10, 3);
        long early = trip(ra, "MORNING", v, d, d2, LocalTime.of(7, 30), d2.atTime(7, 27), "COMPLETED");
        long cancelled = trip(rb, "AFTERNOON", v, d, d3, LocalTime.of(7, 0), null, "CANCELLED");
        long moving = trip(ra, "MORNING", v, d, d3, LocalTime.of(8, 0), d3.atTime(8, 12), "IN_PROGRESS");
        long planned = trip(ra, "MORNING", v, d, d3, null, null, "PLANNED");

        ResponseEntity<byte[]> response = getBytes(
                "/api/reports/punctuality?from=2093-10-01&to=2093-10-31&driverId=" + d + "&format=csv", admin);
        assertCsvHeaders(response, "rapor-dakiklik-2093-10-01_2093-10-31.csv");
        assertThat(csvLines(response.getBody())).containsExactly(
                "Sefer ID;Tarih;Güzergâh;Yön;Şoför;Planlanan çıkış;Başlama;Gecikme (dk);Durum",
                early + ";2093-10-02;CP1 " + u + ";Toplama;'+Şoför " + u + ";07:30;07:27;-3;Tamamlandı",
                cancelled + ";2093-10-03;CP2 " + u + ";Dağıtım;'+Şoför " + u + ";07:00;;;İptal edildi",
                moving + ";2093-10-03;CP1 " + u + ";Toplama;'+Şoför " + u + ";08:00;08:12;12;Yolda",
                planned + ";2093-10-03;CP1 " + u + ";Toplama;'+Şoför " + u + ";;;;Planlandı");
    }

    @Test
    void occupancyCsv_rowWithDecimalCommaAndNullCells() {
        User admin = admin();
        String u = uid();
        long r = route("@Hat " + u, "MORNING", true);
        long empty = route("CO boş " + u, "AFTERNOON", true);
        long s1 = student("Occ1 " + u, null, null);
        long s2 = student("Occ2 " + u, null, null);
        assign(s1, r, "MORNING", LocalDate.of(2093, 10, 1), null);
        long d = driver("Occ Şoför " + u);
        LocalDate a = LocalDate.of(2093, 10, 7);
        LocalDate b = LocalDate.of(2093, 10, 8);
        long t1 = trip(r, "MORNING", vehicle(8), d, a, LocalTime.of(7, 0), a.atTime(7, 0), "COMPLETED");
        long t2 = trip(r, "MORNING", vehicle(8), d, b, LocalTime.of(7, 0), b.atTime(7, 0), "COMPLETED");
        event(t1, s1, "BOARDING", admin);
        event(t2, s1, "BOARDING", admin);
        event(t2, s2, "BOARDING", admin);

        ResponseEntity<byte[]> response = getBytes(
                "/api/reports/occupancy?from=2093-10-01&to=2093-10-31&routeId=" + r + "&format=csv", admin);
        assertCsvHeaders(response, "rapor-doluluk-2093-10-01_2093-10-31.csv");
        assertThat(csvLines(response.getBody())).containsExactly(
                "Güzergâh ID;Güzergâh;Yön;Atanan;Kapasite;Doluluk (%);Sefer;Ortalama binen;En çok binen",
                r + ";'@Hat " + u + ";Toplama;1;8;13;2;1,5;2");

        ResponseEntity<byte[]> nulls = getBytes(
                "/api/reports/occupancy?from=2093-10-01&to=2093-10-31&routeId=" + empty + "&format=csv", admin);
        assertThat(csvLines(nulls.getBody())).containsExactly(
                "Güzergâh ID;Güzergâh;Yön;Atanan;Kapasite;Doluluk (%);Sefer;Ortalama binen;En çok binen",
                empty + ";CO boş " + u + ";Dağıtım;0;;;0;;");
    }

    @Test
    void monthlyCsv_keyValueRowsMoneyWithCommaAndMethodLabels() {
        User admin = admin();
        String u = uid();
        long r = route("CM " + u, "MORNING", true);
        long a = student("Aylık A " + u, null, null);
        long b = student("Aylık B " + u, null, null);
        assign(a, r, "MORNING", LocalDate.of(2093, 11, 1), null);
        assign(b, r, "MORNING", LocalDate.of(2093, 11, 1), null);
        LocalDate day = LocalDate.of(2093, 11, 4);
        long t = trip(r, "MORNING", vehicle(10), driver("CM Şoför " + u), day, LocalTime.of(7, 0), day.atTime(7, 0),
                "COMPLETED");
        event(t, a, "BOARDING", admin);
        event(t, b, "ABSENCE", admin);
        charge(a, "2093-11", "1234.50");
        payment(a, "1000.00", "CASH", "COMPLETED", LocalDateTime.of(2093, 11, 10, 10, 0), admin);
        payment(a, "35.10", "OTHER", "COMPLETED", LocalDateTime.of(2093, 11, 11, 10, 0), admin);

        ResponseEntity<byte[]> response = getBytes("/api/reports/monthly-summary?month=2093-11&format=csv", admin);
        assertCsvHeaders(response, "rapor-aylik-2093-11.csv");
        List<String> lines = csvLines(response.getBody());
        assertThat(lines.subList(0, 13)).containsExactly(
                "Bölüm;Kalem;Değer",
                "Dönem;Ay;2093-11",
                "Operasyon;Toplam sefer;1",
                "Operasyon;Tamamlanan;1",
                "Operasyon;İptal;0",
                "Operasyon;Zamanında;1",
                "Operasyon;Geç;0",
                "Operasyon;Ortalama gecikme (dk);0,0",
                "Operasyon;Bindi;1",
                "Operasyon;Gelmedi;1",
                "Operasyon;Devam oranı;0,5000",
                "Finans;Tahakkuk;1234,50",
                "Finans;Tahsilat;1035,10");
        assertThat(lines.subList(13, 15)).containsExactlyInAnyOrder(
                "Finans;Tahsilat - Nakit;1000,00", "Finans;Tahsilat - Diğer;35,10");
        assertThat(lines.get(15)).matches("Finans;Toplam alacak;-?\\d+,\\d{2}");
        assertThat(lines.get(16)).isEqualTo("En çok devamsızlık;Aylık B " + u + ";1");
        assertThat(lines).hasSize(17);

        // Boş ay: ortalama gecikme boş hücre.
        List<String> empty = csvLines(getBytes("/api/reports/monthly-summary?month=2093-12&format=csv", admin)
                .getBody());
        assertThat(empty).contains("Operasyon;Ortalama gecikme (dk);", "Operasyon;Devam oranı;0,0000",
                "Finans;Tahakkuk;0,00");
    }

    // ------------------------------------------------------------------------------------------------
    // Doğrulama (400) ve yetki (401/403)
    // ------------------------------------------------------------------------------------------------

    private static final List<String> RANGE_ENDPOINTS = List.of("/api/reports/attendance", "/api/reports/punctuality",
            "/api/reports/occupancy");

    private void expect400(User admin, String url) {
        ResponseEntity<String> response = get(url, auth(admin));
        assertThat(response.getStatusCode()).as(url + " → " + response.getBody()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void rangeEndpoints_validationErrors_return400() {
        User admin = admin();
        for (String ep : RANGE_ENDPOINTS) {
            expect400(admin, ep);
            expect400(admin, ep + "?from=2093-01-01");
            expect400(admin, ep + "?to=2093-01-31");
            expect400(admin, ep + "?from=2093-02-01&to=2093-01-31");
            expect400(admin, ep + "?from=2093-01-01&to=2094-01-02");      // 367 gün
            expect400(admin, ep + "?from=2093-13-01&to=2093-01-31");
            expect400(admin, ep + "?from=abc&to=2093-01-31");
            expect400(admin, ep + "?from=2093-01-01&to=2093-02-30");
            expect400(admin, ep + "?from=2093-01-01&to=2093-01-31&routeId=abc");
            expect400(admin, ep + "?from=2093-01-01&to=2093-01-31&format=xml");
            expect400(admin, ep + "?from=2093-01-01&to=2093-01-31&format=pdf");
            // 366 gün (uçlar dahil) kabul edilir.
            assertThat(get(ep + "?from=2093-01-01&to=2094-01-01", auth(admin)).getStatusCode()).as(ep)
                    .isEqualTo(HttpStatus.OK);
            assertThat(get(ep + "?from=2092-01-01&to=2092-12-31", auth(admin)).getStatusCode()).as(ep + " artık yıl")
                    .isEqualTo(HttpStatus.OK);
            // Format, tarih kontrolünden ÖNCE: eksik tarih + bilinmeyen format → format hatası.
            ResponseEntity<String> fmtFirst = get(ep + "?format=xml", auth(admin));
            assertThat(fmtFirst.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
            assertThat(fmtFirst.getBody()).contains("format");
        }
        expect400(admin, "/api/reports/attendance?from=2093-01-01&to=2093-01-31&schoolId=x");
        expect400(admin, "/api/reports/punctuality?from=2093-01-01&to=2093-01-31&driverId=1.5");
        // format=csv ile de doğrulama hataları 400 (CSV değil).
        expect400(admin, "/api/reports/attendance?from=2093-02-01&to=2093-01-31&format=csv");
    }

    @Test
    void monthlySummary_validationErrors_return400() {
        User admin = admin();
        for (String query : List.of("", "?month=", "?month=2093-13", "?month=2093-00", "?month=2093-1",
                "?month=93-01", "?month=2093/01", "?month=abc", "?month=2093-01-01",
                "?month=2093-01&format=xls")) {
            expect400(admin, "/api/reports/monthly-summary" + query);
        }
        ResponseEntity<String> fmtFirst = get("/api/reports/monthly-summary?format=xml", auth(admin));
        assertThat(fmtFirst.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(fmtFirst.getBody()).contains("format");
    }

    @Test
    void allReports_nonAdminRoles403_anonymous401_includingCsv() {
        List<String> urls = List.of(
                "/api/reports/attendance?from=2093-01-01&to=2093-01-31",
                "/api/reports/punctuality?from=2093-01-01&to=2093-01-31",
                "/api/reports/occupancy?from=2093-01-01&to=2093-01-31",
                "/api/reports/monthly-summary?month=2093-01",
                "/api/reports/attendance?from=2093-01-01&to=2093-01-31&format=csv",
                "/api/reports/monthly-summary?month=2093-01&format=csv");
        for (Role role : List.of(Role.DRIVER, Role.HOSTESS, Role.PARENT, Role.STUDENT)) {
            User user = TestUsers.createUser(userRepository, passwordEncoder, role, true);
            for (String url : urls) {
                ResponseEntity<String> response = get(url, auth(user));
                assertThat(response.getStatusCode()).as(role + " " + url).isEqualTo(HttpStatus.FORBIDDEN);
                assertThat(response.getHeaders().getFirst(HttpHeaders.CONTENT_DISPOSITION)).isNull();
            }
        }
        for (String url : urls) {
            assertThat(get(url, new HttpHeaders()).getStatusCode()).as("anonim " + url)
                    .isEqualTo(HttpStatus.UNAUTHORIZED);
        }
    }
}
