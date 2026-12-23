package com.okulservisi.backend.serviceplan;

import static org.assertj.core.api.Assertions.assertThat;

import com.okulservisi.backend.billing.AbstractDebtIntegrationTest.MutableClock;
import com.okulservisi.backend.billing.DebtTestClockConfig;
import com.okulservisi.backend.driver.entity.Driver;
import com.okulservisi.backend.hostess.entity.Hostess;
import com.okulservisi.backend.parent.entity.Parent;
import com.okulservisi.backend.route.entity.Route;
import com.okulservisi.backend.route.entity.RouteDirection;
import com.okulservisi.backend.route.entity.Stop;
import com.okulservisi.backend.serviceplan.service.ServicePlanGenerator;
import com.okulservisi.backend.student.entity.Student;
import com.okulservisi.backend.support.AbstractOperationsTest;
import com.okulservisi.backend.user.entity.Role;
import com.okulservisi.backend.user.entity.User;
import com.okulservisi.backend.vehicle.entity.Vehicle;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * docs/API.md §33 (Sprint 14) entegrasyon testleri için ortak taban: ayarlanabilir saat (§32 testleriyle aynı
 * {@link DebtTestClockConfig} — aynı Spring bağlamı yeniden kullanılır), plan/sefer/bildirim yardımcıları.
 *
 * <p>İzolasyon: {@link ServicePlanGenerator#run(LocalDate)} DB'deki TÜM planları işler ve tatiller küreseldir. Bu
 * yüzden her test {@link #newToday()} ile kendine ait, 2091+ yılında, diğerlerinden 40 hafta uzak bir "bugün"
 * (her zaman Pazartesi) alır; testlerdeki planların hepsi {@code validTo} ile bu pencerede biter.
 */
@Import(DebtTestClockConfig.class)
abstract class AbstractServicePlanTest extends AbstractOperationsTest {

    protected static final String PLANS = "/api/service-plans";
    protected static final String HOLIDAYS = "/api/service-holidays";
    protected static final List<String> MON_FRI = List.of("MONDAY", "TUESDAY", "WEDNESDAY", "THURSDAY", "FRIDAY");

    private static final LocalDate BASE = LocalDate.of(2091, 1, 1).with(TemporalAdjusters.nextOrSame(DayOfWeek.MONDAY));
    private static final AtomicInteger WINDOW = new AtomicInteger();

    @Autowired protected MutableClock clock;
    @Autowired protected ObjectMapper objectMapper;
    @Autowired protected JdbcTemplate jdbc;
    @Autowired protected ServicePlanGenerator generator;

    private User admin;

    @AfterEach
    void resetClock() {
        clock.reset();
    }

    // ------------------------------------------------------------------ saat

    /** Bu teste ait yeni bir Pazartesi "bugün" ayarlar ve döndürür. */
    protected LocalDate newToday() {
        LocalDate day = BASE.plusWeeks(40L * WINDOW.getAndIncrement());
        setToday(day);
        return day;
    }

    protected void setToday(LocalDate day) {
        clock.set(day.atTime(LocalTime.NOON).atZone(ISTANBUL).toInstant());
    }

    // ------------------------------------------------------------------ fixture'lar

    protected User admin() {
        if (admin == null) {
            admin = user(Role.ADMIN);
        }
        return admin;
    }

    /** Araç + şoför + hostes. */
    protected static final class Crew {
        public Vehicle vehicle;
        public Driver driver;
        public Hostess hostess;
    }

    protected Crew crew() {
        Crew c = new Crew();
        c.vehicle = vehicle();
        c.driver = driver();
        c.hostess = hostess();
        return c;
    }

    protected Route namedRoute(String prefix, RouteDirection direction, LocalTime targetTime) {
        Route route = new Route();
        route.setName(prefix + " " + UUID.randomUUID().toString().substring(0, 8));
        route.setDirection(direction);
        route.setTargetTime(targetTime);
        route.setActive(true);
        return routeRepository.save(route);
    }

    /** Güzergâhta durak + o durağa atanmış öğrenci (hesaplı) + aktif velisi. */
    protected static final class Family {
        public Student student;
        public User studentUser;
        public Parent parent;
        public User parentUser;
    }

    protected Family family(Route route, LocalDate from) {
        Stop stop = stop(route, 1);
        Family f = new Family();
        f.studentUser = user(Role.STUDENT);
        f.student = student("Öğrenci " + UUID.randomUUID().toString().substring(0, 6), f.studentUser);
        assign(f.student, stop, from, null);
        f.parent = parentOf(f.student);
        f.parentUser = f.parent.getUser();
        return f;
    }

    // ------------------------------------------------------------------ HTTP

    protected ResponseEntity<String> call(User user, HttpMethod method, String url, Object body) {
        HttpHeaders headers = user == null ? new HttpHeaders() : auth(user);
        headers.setContentType(MediaType.APPLICATION_JSON);
        return restTemplate().exchange(url, method, new HttpEntity<>(body, headers), String.class);
    }

    protected JsonNode json(ResponseEntity<String> response, HttpStatus expected) {
        assertThat(response.getStatusCode().value()).as(response.getBody()).isEqualTo(expected.value());
        return response.getBody() == null ? null : objectMapper.readTree(response.getBody());
    }

    protected int status(User user, HttpMethod method, String url, Object body) {
        return call(user, method, url, body).getStatusCode().value();
    }

    /** Plan isteği gövdesi (null alanlar yazılmaz). */
    protected Map<String, Object> planBody(Route route, Crew crew, String time, List<String> weekdays, LocalDate from,
            LocalDate to) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("routeId", route.getId());
        body.put("vehicleId", crew.vehicle.getId());
        body.put("driverId", crew.driver.getId());
        if (crew.hostess != null) {
            body.put("hostessId", crew.hostess.getId());
        }
        if (time != null) {
            body.put("plannedStartTime", time);
        }
        body.put("weekdays", weekdays);
        body.put("validFrom", from.toString());
        if (to != null) {
            body.put("validTo", to.toString());
        }
        return body;
    }

    protected JsonNode createPlan(Map<String, Object> body) {
        return json(call(admin(), HttpMethod.POST, PLANS, body), HttpStatus.CREATED);
    }

    protected static Map<String, Object> map(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put((String) kv[i], kv[i + 1]);
        }
        return m;
    }

    protected JsonNode addHoliday(LocalDate from, LocalDate to, String name) {
        Map<String, Object> body = map("from", from.toString(), "name", name);
        if (to != null) {
            body.put("to", to.toString());
        }
        return json(call(admin(), HttpMethod.POST, HOLIDAYS, body), HttpStatus.CREATED);
    }

    /** Elle (plansız) sefer: {@code POST /api/trips}. */
    protected JsonNode manualTrip(Route route, Crew crew, LocalDate date, String time) {
        Map<String, Object> body = map("routeId", route.getId(), "vehicleId", crew.vehicle.getId(), "driverId",
                crew.driver.getId(), "businessDate", date.toString(), "direction", route.getDirection().name(),
                "plannedStartTime", time);
        if (crew.hostess != null) {
            body.put("hostessId", crew.hostess.getId());
        }
        return json(call(admin(), HttpMethod.POST, "/api/trips", body), HttpStatus.OK);
    }

    // ------------------------------------------------------------------ DB okuma

    /** Plana bağlı seferlerin ham satırları, tarih sırasıyla. */
    protected List<Map<String, Object>> planTrips(long planId) {
        return jdbc.queryForList("SELECT id, business_date, status, vehicle_id, driver_id, hostess_id, "
                + "planned_start_time, manually_modified, cancellation_reason FROM trip WHERE service_plan_id = ? "
                + "ORDER BY business_date, id", planId);
    }

    protected List<Map<String, Object>> routeTrips(long routeId) {
        return jdbc.queryForList("SELECT id, business_date, status, vehicle_id, driver_id, hostess_id, "
                + "planned_start_time, manually_modified, service_plan_id, cancellation_reason FROM trip "
                + "WHERE route_id = ? ORDER BY business_date, id", routeId);
    }

    protected static List<LocalDate> dates(List<Map<String, Object>> rows) {
        List<LocalDate> out = new ArrayList<>();
        rows.forEach(r -> out.add(((java.sql.Date) r.get("business_date")).toLocalDate()));
        return out;
    }

    protected static LocalDate dateOf(Map<String, Object> row) {
        return ((java.sql.Date) row.get("business_date")).toLocalDate();
    }

    protected static long idOf(Map<String, Object> row) {
        return ((Number) row.get("id")).longValue();
    }

    /** {@code [from, to]} aralığındaki Pzt–Cum günleri. */
    protected static List<LocalDate> weekdaysBetween(LocalDate from, LocalDate to) {
        List<LocalDate> out = new ArrayList<>();
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
            if (d.getDayOfWeek() != DayOfWeek.SATURDAY && d.getDayOfWeek() != DayOfWeek.SUNDAY) {
                out.add(d);
            }
        }
        return out;
    }

    protected long count(User recipient, String eventKey) {
        return notificationCount(recipient, eventKey);
    }

    protected long countLike(User recipient, String eventKeyPattern) {
        Long n = jdbc.queryForObject("SELECT count(*) FROM notification WHERE recipient_user_id = ? AND event_key LIKE ?",
                Long.class, recipient.getId(), eventKeyPattern);
        return n == null ? 0 : n;
    }

    protected long countLikeAll(String eventKeyPattern) {
        Long n = jdbc.queryForObject("SELECT count(*) FROM notification WHERE event_key LIKE ?", Long.class,
                eventKeyPattern);
        return n == null ? 0 : n;
    }

    protected List<String> bodies(User recipient, String eventKeyPattern) {
        return jdbc.queryForList("SELECT body FROM notification WHERE recipient_user_id = ? AND event_key LIKE ? "
                + "ORDER BY id", String.class, recipient.getId(), eventKeyPattern);
    }

    /** Sefere bağlı kayıt (operasyon kaydı) — plan/tatil kaldırmada sefer silinmez, iptal edilir. */
    protected void addIncident(long tripId) {
        jdbc.update("INSERT INTO trip_incident (trip_id, type, status, note, reported_by_user_id) "
                + "VALUES (?, 'DELAY', 'RECORDED', 'test', ?)", tripId, admin().getId());
    }
}
