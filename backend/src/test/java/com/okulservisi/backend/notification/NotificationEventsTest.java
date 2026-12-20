package com.okulservisi.backend.notification;

import static org.assertj.core.api.Assertions.assertThat;

import com.okulservisi.backend.attendance.dto.request.AbsenceNoticeCreateRequest;
import com.okulservisi.backend.attendance.dto.request.AbsenceRequest;
import com.okulservisi.backend.attendance.dto.request.BoardingRequest;
import com.okulservisi.backend.attendance.dto.request.DropoffRequest;
import com.okulservisi.backend.attendance.dto.response.AbsenceNoticeResponse;
import com.okulservisi.backend.attendance.dto.response.AttendanceEventResponse;
import com.okulservisi.backend.auth.dto.request.RegistrationRequestCreateRequest;
import com.okulservisi.backend.auth.dto.request.VerifyEmailRequest;
import com.okulservisi.backend.auth.entity.RegistrationRequest;
import com.okulservisi.backend.auth.entity.RegistrationRequestStatus;
import com.okulservisi.backend.auth.entity.RegistrationVerificationToken;
import com.okulservisi.backend.auth.repository.RegistrationRequestRepository;
import com.okulservisi.backend.auth.repository.RegistrationVerificationTokenRepository;
import com.okulservisi.backend.auth.security.OpaqueTokenGenerator;
import com.okulservisi.backend.notification.dto.request.NotificationBroadcastRequest;
import com.okulservisi.backend.notification.entity.Notification;
import com.okulservisi.backend.notification.entity.NotificationCategory;
import com.okulservisi.backend.notification.entity.NotificationChannel;
import com.okulservisi.backend.parent.entity.Parent;
import com.okulservisi.backend.parent.entity.ParentStudentLink;
import com.okulservisi.backend.route.entity.Route;
import com.okulservisi.backend.route.entity.RouteDirection;
import com.okulservisi.backend.student.entity.Student;
import com.okulservisi.backend.support.AbstractOperationsTest;
import com.okulservisi.backend.tracking.entity.VehicleLocation;
import com.okulservisi.backend.tracking.repository.VehicleLocationRepository;
import com.okulservisi.backend.trip.dto.request.TripCancelRequest;
import com.okulservisi.backend.trip.dto.request.TripCreateRequest;
import com.okulservisi.backend.trip.dto.response.TripResponse;
import com.okulservisi.backend.trip.entity.Trip;
import com.okulservisi.backend.trip.entity.TripStatus;
import com.okulservisi.backend.trip.service.TripNotificationScheduler;
import com.okulservisi.backend.user.entity.Role;
import com.okulservisi.backend.user.entity.User;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Sprint 8 — docs/API.md §28 (V25): bildirim {@code category}/{@code link}, {@code unread-count},
 * {@code read-all} ve yeni sefer/yoklama/personel/yönetici olayları; §21 olaylarının kategori taşıması.
 * Gerçek PostgreSQL (Testcontainers). Cron zamanlayıcıları test profilinde kapalı
 * ({@code app.notifications.scheduler.enabled=false}); zaman/tarih alan aşırı yüklemeler doğrudan çağrılır.
 * Her test benzersiz kullanıcı/sefer üretir; sayımlar alıcı + {@code event_key} bazındadır (yöneticiye giden
 * olaylar paylaşılan DB'deki TÜM aktif ADMIN'lere gittiği için ADMIN sayımları yalnız kendi anahtarıyla yapılır).
 */
class NotificationEventsTest extends AbstractOperationsTest {

    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private TripNotificationScheduler scheduler;
    @Autowired private VehicleLocationRepository vehicleLocationRepository;
    @Autowired private RegistrationRequestRepository registrationRequestRepository;
    @Autowired private RegistrationVerificationTokenRepository registrationVerificationTokenRepository;
    @Autowired private OpaqueTokenGenerator opaqueTokenGenerator;

    // ---------------------------------------------------------------- yardımcılar

    private <T> ResponseEntity<T> post(String url, Object body, HttpHeaders headers, Class<T> type) {
        return restTemplate().exchange(url, HttpMethod.POST, new HttpEntity<>(body, headers), type);
    }

    /** Alıcının tüm bildirim satırları (eskiden yeniye). */
    private List<Map<String, Object>> rows(User recipient) {
        return jdbcTemplate.queryForList("select title, body, category, link, event_key, channel, is_read "
                + "from notification where recipient_user_id = ? order by id", recipient.getId());
    }

    private Map<String, Object> row(User recipient, String eventKey) {
        List<Map<String, Object>> matches = rows(recipient).stream()
                .filter(r -> eventKey.equals(r.get("event_key"))).toList();
        assertThat(matches).as("%s için tek satır", eventKey).hasSize(1);
        return matches.get(0);
    }

    private long countByCategory(User recipient, NotificationCategory category) {
        return rows(recipient).stream().filter(r -> category.name().equals(r.get("category"))).count();
    }

    private long countKeyPrefix(User recipient, String prefix) {
        return rows(recipient).stream()
                .filter(r -> r.get("event_key") != null && ((String) r.get("event_key")).startsWith(prefix)).count();
    }

    private Notification saveNotification(User recipient, NotificationChannel channel, boolean read,
            NotificationCategory category, String link) {
        Notification n = new Notification();
        n.setRecipient(recipient);
        n.setChannel(channel);
        n.setTitle("Başlık " + UUID.randomUUID());
        n.setBody("gövde");
        n.setRead(read);
        if (category != null) {
            n.setCategory(category);
        }
        n.setLink(link);
        return notificationRepository.save(n);
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> apiList(User user) {
        ResponseEntity<Map> response = restTemplate().exchange("/api/notifications?size=100", HttpMethod.GET,
                new HttpEntity<>(auth(user)), Map.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        return (List<Map<String, Object>>) response.getBody().get("content");
    }

    private long unreadCount(User user) {
        ResponseEntity<Map> response = restTemplate().exchange("/api/notifications/unread-count", HttpMethod.GET,
                new HttpEntity<>(auth(user)), Map.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        return ((Number) response.getBody().get("count")).longValue();
    }

    private int readAll(User user) {
        ResponseEntity<Map> response = post("/api/notifications/read-all", null, auth(user), Map.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        return ((Number) response.getBody().get("updated")).intValue();
    }

    private Instant istanbul(LocalDate date, int hour, int minute) {
        return date.atTime(hour, minute).atZone(ISTANBUL).toInstant();
    }

    // ---------------------------------------------------------------- liste: category/link

    @Test
    void list_exposesCategoryAndLink_legacyRowsAreOtherWithNullLink() {
        User parent = user(Role.PARENT);
        Notification legacy = saveNotification(parent, NotificationChannel.IN_APP, false, null, null);
        Notification modern = saveNotification(parent, NotificationChannel.IN_APP, false,
                NotificationCategory.TRIP_STATUS, "/servisim");

        List<Map<String, Object>> items = apiList(parent);
        Map<String, Object> legacyItem = items.stream()
                .filter(i -> ((Number) i.get("id")).longValue() == legacy.getId()).findFirst().orElseThrow();
        Map<String, Object> modernItem = items.stream()
                .filter(i -> ((Number) i.get("id")).longValue() == modern.getId()).findFirst().orElseThrow();
        assertThat(legacyItem.get("category")).isEqualTo("OTHER");
        assertThat(legacyItem).containsKey("link");
        assertThat(legacyItem.get("link")).isNull();
        assertThat(modernItem.get("category")).isEqualTo("TRIP_STATUS");
        assertThat(modernItem.get("link")).isEqualTo("/servisim");
    }

    // ---------------------------------------------------------------- unread-count + read-all

    @Test
    void unreadCount_countsOnlyOwnUnreadInApp() {
        User me = user(Role.PARENT);
        User other = user(Role.PARENT);
        assertThat(unreadCount(me)).isZero();
        saveNotification(me, NotificationChannel.IN_APP, false, NotificationCategory.OPERATIONS, null);
        saveNotification(me, NotificationChannel.IN_APP, false, null, null);
        saveNotification(me, NotificationChannel.IN_APP, true, null, null);
        saveNotification(me, NotificationChannel.EMAIL, false, null, null);
        saveNotification(other, NotificationChannel.IN_APP, false, null, null);

        assertThat(unreadCount(me)).as("yalnız kendi okunmamış IN_APP'leri (EMAIL ve okunmuş hariç)").isEqualTo(2);
        assertThat(unreadCount(other)).isEqualTo(1);
    }

    @Test
    void readAll_marksOnlyOwnUnread_isIdempotent_otherUserUntouched() {
        User me = user(Role.DRIVER);
        User other = user(Role.DRIVER);
        saveNotification(me, NotificationChannel.IN_APP, false, null, null);
        saveNotification(me, NotificationChannel.IN_APP, false, NotificationCategory.REMINDER, "/seferler");
        saveNotification(me, NotificationChannel.EMAIL, false, null, null);
        saveNotification(me, NotificationChannel.IN_APP, true, null, null);
        Notification othersUnread = saveNotification(other, NotificationChannel.IN_APP, false, null, null);

        assertThat(readAll(me)).as("kendi okunmamışları: 2 IN_APP + 1 EMAIL").isEqualTo(3);
        assertThat(unreadCount(me)).isZero();
        assertThat(rows(me)).allSatisfy(r -> assertThat(r.get("is_read")).isEqualTo(true));

        assertThat(readAll(me)).as("idempotent: ikinci çağrı hiçbir şey değiştirmez").isZero();

        assertThat(unreadCount(other)).isEqualTo(1);
        assertThat(notificationRepository.findById(othersUnread.getId()).orElseThrow().isRead()).isFalse();
    }

    @Test
    void unreadCountAndReadAll_requireAuthentication() {
        assertThat(restTemplate().exchange("/api/notifications/unread-count", HttpMethod.GET, HttpEntity.EMPTY,
                String.class).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(restTemplate().exchange("/api/notifications/read-all", HttpMethod.POST, HttpEntity.EMPTY,
                String.class).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void unreadCountAndReadAll_allowedForEveryRole() {
        for (Role role : List.of(Role.ADMIN, Role.DRIVER, Role.HOSTESS, Role.PARENT, Role.STUDENT)) {
            User u = user(role);
            saveNotification(u, NotificationChannel.IN_APP, false, null, null);
            assertThat(unreadCount(u)).as(role.name()).isEqualTo(1);
            assertThat(readAll(u)).as(role.name()).isEqualTo(1);
            assertThat(unreadCount(u)).as(role.name()).isZero();
        }
    }

    // ---------------------------------------------------------------- sefer oluşturuldu / başlatıldı

    @Test
    void tripCreated_notifiesAssignedDriverAndHostess_operations_familyNot() {
        Scenario s = scenario(RouteDirection.MORNING, LocalDate.of(2026, 11, 2));
        String driverKey = "trip:" + s.trip.id() + ":created:" + s.driver.getUser().getId();
        String hostessKey = "trip:" + s.trip.id() + ":created:" + s.hostess.getUser().getId();

        assertThat(notificationCount(s.driver.getUser(), driverKey)).isEqualTo(1);
        assertThat(notificationCount(s.hostess.getUser(), hostessKey)).isEqualTo(1);
        Map<String, Object> r = row(s.driver.getUser(), driverKey);
        assertThat(r.get("category")).isEqualTo("OPERATIONS");
        assertThat(r.get("link")).isEqualTo("/seferler/" + s.trip.id());
        assertThat(r.get("title")).isEqualTo("Yeni sefer planlandı");

        String prefix = "trip:" + s.trip.id() + ":created";
        assertThat(countKeyPrefix(s.parentUser, prefix)).isZero();
        assertThat(countKeyPrefix(s.studentUser, prefix)).isZero();
        assertThat(countKeyPrefix(s.admin, prefix)).isZero();
    }

    @Test
    void tripCreated_withoutHostess_onlyDriverNotified() {
        User admin = user(Role.ADMIN);
        Route route = route(RouteDirection.AFTERNOON);
        var driver = driver();
        ResponseEntity<TripResponse> created = post("/api/trips", new TripCreateRequest(route.getId(),
                vehicle().getId(), driver.getId(), null, LocalDate.of(2026, 11, 3), RouteDirection.AFTERNOON,
                LocalTime.of(16, 0)), auth(admin), TripResponse.class);
        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.OK);
        Long tripId = created.getBody().id();
        assertThat(notificationCount(driver.getUser(), "trip:" + tripId + ":created:" + driver.getUser().getId()))
                .isEqualTo(1);
    }

    @Test
    void tripStarted_notifiesRosterStudentsAndActiveParentsOnce_staffAndInactiveParentNot() {
        Scenario s = scenario(RouteDirection.MORNING, LocalDate.of(2026, 11, 4));
        // İkinci veli: bağı pasif → bildirim almaz.
        Parent inactiveParent = parentOf(s.student);
        for (ParentStudentLink link : parentStudentLinkRepository.findByStudentIdAndActiveTrue(s.student.getId())) {
            if (link.getParent().getId().equals(inactiveParent.getId())) {
                link.setActive(false);
                parentStudentLinkRepository.save(link);
            }
        }
        // Yolcu listesinde olmayan öğrencinin velisi → bildirim almaz.
        Student outsider = student("Dışarıdaki " + UUID.randomUUID().toString().substring(0, 6), null);
        Parent outsiderParent = parentOf(outsider);

        ResponseEntity<TripResponse> started = post("/api/trips/" + s.trip.id() + "/start", null,
                auth(s.driver.getUser()), TripResponse.class);
        assertThat(started.getStatusCode()).isEqualTo(HttpStatus.OK);

        String key = "trip:" + s.trip.id() + ":started";
        assertThat(notificationCount(s.parentUser, key)).isEqualTo(1);
        assertThat(notificationCount(s.studentUser, key)).isEqualTo(1);
        assertThat(notificationCount(inactiveParent.getUser(), key)).isZero();
        assertThat(notificationCount(outsiderParent.getUser(), key)).isZero();
        assertThat(notificationCount(s.driver.getUser(), key)).isZero();
        assertThat(notificationCount(s.hostess.getUser(), key)).isZero();
        assertThat(notificationCount(s.admin, key)).isZero();

        Map<String, Object> r = row(s.parentUser, key);
        assertThat(r.get("category")).isEqualTo("TRIP_STATUS");
        assertThat(r.get("link")).isEqualTo("/servisim");
        assertThat(r.get("title")).isEqualTo("Servis yola çıktı");
        assertThat((String) r.get("body")).contains(s.student.getFullName()).contains(s.route.getName());

        // Tekrar başlatma: 409, ikinci bildirim yok.
        assertThat(post("/api/trips/" + s.trip.id() + "/start", null, auth(s.hostess.getUser()), String.class)
                .getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(notificationCount(s.parentUser, key)).isEqualTo(1);
        assertThat(notificationCount(s.studentUser, key)).isEqualTo(1);
    }

    // ---------------------------------------------------------------- §21 olayları artık kategori taşır

    @Test
    void cancel_existingEventCarriesOperationsCategory_andRoleBasedLink() {
        Scenario s = scenario(RouteDirection.MORNING, LocalDate.of(2026, 11, 5));
        ResponseEntity<TripResponse> cancelled = post("/api/trips/" + s.trip.id() + "/cancel",
                new TripCancelRequest("Kar"), auth(s.admin), TripResponse.class);
        assertThat(cancelled.getStatusCode()).isEqualTo(HttpStatus.OK);

        Map<String, Object> parentItem = apiList(s.parentUser).stream()
                .filter(i -> "Sefer iptal edildi".equals(i.get("title"))).findFirst().orElseThrow();
        assertThat(parentItem.get("category")).isEqualTo("OPERATIONS");
        assertThat(parentItem.get("link")).isEqualTo("/servisim");

        Map<String, Object> driverItem = apiList(s.driver.getUser()).stream()
                .filter(i -> "Sefer iptal edildi".equals(i.get("title"))).findFirst().orElseThrow();
        assertThat(driverItem.get("category")).isEqualTo("OPERATIONS");
        assertThat(driverItem.get("link")).isEqualTo("/seferler/" + s.trip.id());
    }

    @Test
    void broadcast_isAnnouncementCategory() {
        Scenario s = scenario(RouteDirection.MORNING, LocalDate.of(2026, 11, 6));
        String title = "Duyuru " + UUID.randomUUID();
        ResponseEntity<String> response = post("/api/notifications/broadcast",
                new NotificationBroadcastRequest(title, "Yarın okul tatil.", null, List.of(s.student.getId()), null),
                auth(s.admin), String.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        List<Map<String, Object>> inApp = rows(s.parentUser).stream()
                .filter(r -> title.equals(r.get("title")) && "IN_APP".equals(r.get("channel"))).toList();
        assertThat(inApp).hasSize(1);
        assertThat(inApp.get(0).get("category")).isEqualTo("ANNOUNCEMENT");
    }

    // ---------------------------------------------------------------- yoklama

    @Test
    void attendance_morning_boardingAndDropoff_titles_toFamilyOnly() {
        Scenario s = scenario(RouteDirection.MORNING, LocalDate.of(2026, 11, 9));
        markInProgress(s);
        String base = "/api/trips/" + s.trip.id() + "/attendance-events";

        ResponseEntity<AttendanceEventResponse> boarding = post(base + "/boardings",
                new BoardingRequest(s.student.getId()), auth(s.hostess.getUser()), AttendanceEventResponse.class);
        assertThat(boarding.getStatusCode()).isEqualTo(HttpStatus.OK);
        String boardKey = "attendance-event:" + boarding.getBody().id();
        assertThat(notificationCount(s.parentUser, boardKey)).isEqualTo(1);
        assertThat(notificationCount(s.studentUser, boardKey)).isEqualTo(1);
        Map<String, Object> r = row(s.parentUser, boardKey);
        assertThat(r.get("title")).isEqualTo("Servise bindi");
        assertThat(r.get("category")).isEqualTo("ATTENDANCE");
        assertThat(r.get("link")).isEqualTo("/servisim");

        ResponseEntity<AttendanceEventResponse> dropoff = post(base + "/dropoffs",
                new DropoffRequest(s.student.getId()), auth(s.driver.getUser()), AttendanceEventResponse.class);
        assertThat(dropoff.getStatusCode()).isEqualTo(HttpStatus.OK);
        String dropKey = "attendance-event:" + dropoff.getBody().id();
        assertThat(row(s.parentUser, dropKey).get("title")).isEqualTo("Okula ulaştı");
        assertThat(notificationCount(s.studentUser, dropKey)).isEqualTo(1);

        // Personel ve yönetici yoklama bildirimi almaz.
        assertThat(countByCategory(s.driver.getUser(), NotificationCategory.ATTENDANCE)).isZero();
        assertThat(countByCategory(s.hostess.getUser(), NotificationCategory.ATTENDANCE)).isZero();
        assertThat(notificationCount(s.admin, boardKey)).isZero();

        // Tekrarlanan biniş: 409, yeni bildirim yok.
        assertThat(post(base + "/boardings", new BoardingRequest(s.student.getId()), auth(s.hostess.getUser()),
                String.class).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(countByCategory(s.parentUser, NotificationCategory.ATTENDANCE)).isEqualTo(2);
    }

    @Test
    void attendance_afternoon_dropoffIsEveBirakildi_andAbsenceIsServiseBinmedi() {
        LocalDate date = LocalDate.of(2026, 11, 10);
        Scenario s = scenario(RouteDirection.AFTERNOON, date);
        Student absent = student("Gelmeyen " + UUID.randomUUID().toString().substring(0, 6), null);
        assign(absent, s.stop2, date.minusDays(10), null);
        Parent absentParent = parentOf(absent);
        markInProgress(s);
        String base = "/api/trips/" + s.trip.id() + "/attendance-events";

        AttendanceEventResponse boarding = post(base + "/boardings", new BoardingRequest(s.student.getId()),
                auth(s.driver.getUser()), AttendanceEventResponse.class).getBody();
        assertThat(row(s.parentUser, "attendance-event:" + boarding.id()).get("title")).isEqualTo("Servise bindi");
        AttendanceEventResponse dropoff = post(base + "/dropoffs", new DropoffRequest(s.student.getId()),
                auth(s.driver.getUser()), AttendanceEventResponse.class).getBody();
        assertThat(row(s.parentUser, "attendance-event:" + dropoff.id()).get("title")).isEqualTo("Eve bırakıldı");

        ResponseEntity<AttendanceEventResponse> absence = post(base + "/absences",
                new AbsenceRequest(absent.getId(), "Gelmedi"), auth(s.hostess.getUser()), AttendanceEventResponse.class);
        assertThat(absence.getStatusCode()).isEqualTo(HttpStatus.OK);
        String absKey = "attendance-event:" + absence.getBody().id();
        Map<String, Object> r = row(absentParent.getUser(), absKey);
        assertThat(r.get("title")).isEqualTo("Servise binmedi");
        assertThat(r.get("category")).isEqualTo("ATTENDANCE");
        // Diğer öğrencinin ailesi bu devamsızlık bildirimini almaz.
        assertThat(notificationCount(s.parentUser, absKey)).isZero();
        assertThat(notificationCount(s.studentUser, absKey)).isZero();
    }

    // ---------------------------------------------------------------- veli "servise binmeyecek" (§22)

    @Test
    void absenceNotice_createdAndWithdrawn_notifyDriverAndHostessOnce() {
        Scenario s = scenario(RouteDirection.MORNING, LocalDate.of(2026, 11, 11));
        String url = "/api/trips/" + s.trip.id() + "/absence-notices";
        ResponseEntity<AbsenceNoticeResponse> created = post(url,
                new AbsenceNoticeCreateRequest(s.student.getId(), "Hasta"), auth(s.parentUser),
                AbsenceNoticeResponse.class);
        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        Long noticeId = created.getBody().id();
        String createdKey = "absence-notice:" + noticeId + ":created";

        assertThat(notificationCount(s.driver.getUser(), createdKey)).isEqualTo(1);
        assertThat(notificationCount(s.hostess.getUser(), createdKey)).isEqualTo(1);
        assertThat(notificationCount(s.parentUser, createdKey)).isZero();
        assertThat(notificationCount(s.studentUser, createdKey)).isZero();
        assertThat(notificationCount(s.admin, createdKey)).isZero();
        Map<String, Object> r = row(s.driver.getUser(), createdKey);
        assertThat(r.get("category")).isEqualTo("OPERATIONS");
        assertThat(r.get("link")).isEqualTo("/seferler/" + s.trip.id());
        assertThat((String) r.get("body")).contains(s.student.getFullName()).contains("Hasta");

        // Aynı bildirim tekrar gönderilirse (200, aynı kayıt) ikinci bildirim yok.
        assertThat(post(url, new AbsenceNoticeCreateRequest(s.student.getId(), "Hasta"), auth(s.parentUser),
                AbsenceNoticeResponse.class).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(notificationCount(s.driver.getUser(), createdKey)).isEqualTo(1);

        ResponseEntity<AbsenceNoticeResponse> withdrawn = post(url + "/" + noticeId + "/withdraw", null,
                auth(s.parentUser), AbsenceNoticeResponse.class);
        assertThat(withdrawn.getStatusCode()).isEqualTo(HttpStatus.OK);
        String withdrawnKey = "absence-notice:" + noticeId + ":withdrawn";
        assertThat(notificationCount(s.driver.getUser(), withdrawnKey)).isEqualTo(1);
        assertThat(notificationCount(s.hostess.getUser(), withdrawnKey)).isEqualTo(1);
        assertThat(notificationCount(s.parentUser, withdrawnKey)).isZero();
        assertThat(row(s.hostess.getUser(), withdrawnKey).get("category")).isEqualTo("OPERATIONS");

        // İkinci geri alma: 409, yeni bildirim yok.
        assertThat(post(url + "/" + noticeId + "/withdraw", null, auth(s.parentUser), String.class).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);
        assertThat(notificationCount(s.driver.getUser(), withdrawnKey)).isEqualTo(1);
    }

    // ---------------------------------------------------------------- zamanlayıcı: geç başlama

    @Test
    void lateStart_onlyAfterPlannedPlus15Minutes_toAdminsAndStaff_once() {
        LocalDate date = LocalDate.of(2031, 5, 14);
        Scenario s = scenario(RouteDirection.MORNING, date); // planlanan 07:00
        Scenario started = scenario(RouteDirection.AFTERNOON, date);
        markInProgress(started);
        String key = "trip:" + s.trip.id() + ":late-start";

        scheduler.checkLateStarts(istanbul(date, 7, 10));
        assertThat(notificationCount(s.admin, key)).as("15 dk dolmadı").isZero();
        assertThat(notificationCount(s.driver.getUser(), key)).isZero();

        scheduler.checkLateStarts(istanbul(date, 7, 16));
        assertThat(notificationCount(s.admin, key)).isEqualTo(1);
        assertThat(notificationCount(started.admin, key)).as("tüm aktif ADMIN'ler").isEqualTo(1);
        assertThat(notificationCount(s.driver.getUser(), key)).isEqualTo(1);
        assertThat(notificationCount(s.hostess.getUser(), key)).isEqualTo(1);
        assertThat(notificationCount(s.parentUser, key)).isZero();
        Map<String, Object> r = row(s.admin, key);
        assertThat(r.get("category")).isEqualTo("OPERATIONS");
        assertThat(r.get("link")).isEqualTo("/seferler/" + s.trip.id());

        // Tekrar çalışma: yeni satır yok. Başlamış sefer için olay yok.
        scheduler.checkLateStarts(istanbul(date, 7, 30));
        assertThat(notificationCount(s.admin, key)).isEqualTo(1);
        assertThat(notificationCount(s.driver.getUser(), key)).isEqualTo(1);
        assertThat(notificationCount(s.admin, "trip:" + started.trip.id() + ":late-start")).isZero();

        // Başka günün "şimdi"si bu seferi değerlendirmez.
        Scenario tomorrow = scenario(RouteDirection.MORNING, date.plusDays(1));
        scheduler.checkLateStarts(istanbul(date, 23, 0));
        assertThat(notificationCount(tomorrow.admin, "trip:" + tomorrow.trip.id() + ":late-start")).isZero();
    }

    // ---------------------------------------------------------------- zamanlayıcı: GPS kaybı

    private Scenario inProgress(LocalDate date, Instant startedAt) {
        Scenario s = scenario(RouteDirection.MORNING, date);
        Trip trip = tripRepository.findById(s.trip.id()).orElseThrow();
        trip.setStatus(TripStatus.IN_PROGRESS);
        trip.setStartedAt(startedAt);
        tripRepository.save(trip);
        return s;
    }

    private void location(Scenario s, Instant recordedAt) {
        VehicleLocation location = new VehicleLocation();
        location.setTrip(tripRepository.findById(s.trip.id()).orElseThrow());
        location.setLat(new BigDecimal("41.000000"));
        location.setLng(new BigDecimal("29.000000"));
        location.setRecordedAt(recordedAt.truncatedTo(ChronoUnit.MICROS));
        vehicleLocationRepository.save(location);
    }

    @Test
    void gpsLost_oldOrMissingLocation_notifiesAdminsOncePerTrip_freshNot() {
        Instant now = Instant.now();
        LocalDate date = LocalDate.of(2031, 6, 2);
        Scenario oldLoc = inProgress(date, now.minus(30, ChronoUnit.MINUTES));
        location(oldLoc, now.minus(10, ChronoUnit.MINUTES));
        Scenario freshLoc = inProgress(date, now.minus(30, ChronoUnit.MINUTES));
        location(freshLoc, now.minus(10, ChronoUnit.MINUTES));
        location(freshLoc, now.minus(1, ChronoUnit.MINUTES));
        Scenario noLocLong = inProgress(date, now.minus(10, ChronoUnit.MINUTES));
        Scenario noLocJustStarted = inProgress(date, now.minus(2, ChronoUnit.MINUTES));

        scheduler.checkGpsLost(now);
        scheduler.checkGpsLost(now.plusSeconds(60));

        User admin = oldLoc.admin;
        String oldKey = "trip:" + oldLoc.trip.id() + ":gps-lost";
        assertThat(notificationCount(admin, oldKey)).as("sefer başına bir kez").isEqualTo(1);
        assertThat(notificationCount(admin, "trip:" + freshLoc.trip.id() + ":gps-lost")).isZero();
        assertThat(notificationCount(admin, "trip:" + noLocLong.trip.id() + ":gps-lost")).isEqualTo(1);
        assertThat(notificationCount(admin, "trip:" + noLocJustStarted.trip.id() + ":gps-lost")).isZero();
        Map<String, Object> r = row(admin, oldKey);
        assertThat(r.get("category")).isEqualTo("OPERATIONS");
        assertThat(r.get("link")).isEqualTo("/seferler/" + oldLoc.trip.id());

        // Yalnız ADMIN'ler: personel/aile almaz.
        assertThat(notificationCount(oldLoc.driver.getUser(), oldKey)).isZero();
        assertThat(notificationCount(oldLoc.hostess.getUser(), oldKey)).isZero();
        assertThat(notificationCount(oldLoc.parentUser, oldKey)).isZero();
    }

    // ---------------------------------------------------------------- zamanlayıcı: personel günlük hatırlatma

    @Test
    void staffDailyReminder_oneSummaryPerUser_inTimeOrder_once() {
        LocalDate date = LocalDate.of(2031, 7, 8);
        Scenario s = scenario(RouteDirection.MORNING, date); // 07:00
        Route afternoon = route(RouteDirection.AFTERNOON);
        ResponseEntity<TripResponse> second = post("/api/trips", new TripCreateRequest(afternoon.getId(),
                vehicle().getId(), s.driver.getId(), null, date, RouteDirection.AFTERNOON, LocalTime.of(16, 0)),
                auth(s.admin), TripResponse.class);
        assertThat(second.getStatusCode()).isEqualTo(HttpStatus.OK);
        Scenario otherDay = scenario(RouteDirection.MORNING, date.plusDays(1));
        Scenario cancelled = scenario(RouteDirection.MORNING, date);
        assertThat(post("/api/trips/" + cancelled.trip.id() + "/cancel", new TripCancelRequest("x"),
                auth(cancelled.admin), String.class).getStatusCode()).isEqualTo(HttpStatus.OK);

        scheduler.sendStaffDailyReminders(date);
        scheduler.sendStaffDailyReminders(date);

        String driverKey = "staff-daily:" + s.driver.getUser().getId() + ":" + date;
        String hostessKey = "staff-daily:" + s.hostess.getUser().getId() + ":" + date;
        assertThat(notificationCount(s.driver.getUser(), driverKey)).isEqualTo(1);
        assertThat(notificationCount(s.hostess.getUser(), hostessKey)).isEqualTo(1);
        assertThat(countKeyPrefix(s.driver.getUser(), "staff-daily:")).as("tek özet").isEqualTo(1);

        Map<String, Object> r = row(s.driver.getUser(), driverKey);
        assertThat(r.get("category")).isEqualTo("REMINDER");
        assertThat(r.get("link")).isEqualTo("/seferler");
        String body = (String) r.get("body");
        assertThat(body).contains("2 sefer");
        assertThat(body.indexOf(s.route.getName())).as("saat sırası: 07:00 önce").isGreaterThanOrEqualTo(0)
                .isLessThan(body.indexOf(afternoon.getName()));
        assertThat((String) row(s.hostess.getUser(), hostessKey).get("body")).contains("1 sefer")
                .doesNotContain(afternoon.getName());

        // Başka günün seferi / iptal edilmiş sefer personeli bu gün için hatırlatma almaz; aile almaz.
        assertThat(countKeyPrefix(otherDay.driver.getUser(), "staff-daily:")).isZero();
        assertThat(countKeyPrefix(cancelled.driver.getUser(), "staff-daily:")).isZero();
        assertThat(countKeyPrefix(s.parentUser, "staff-daily:")).isZero();
    }

    // ---------------------------------------------------------------- kayıt talebi → ADMIN'ler

    @Test
    void registrationRequest_notifiesAdminsOnlyWhenEmailVerified() {
        User admin = user(Role.ADMIN);
        User parent = user(Role.PARENT);
        String email = "notif-reg-" + UUID.randomUUID() + "@ssp-test.local";
        assertThat(restTemplate().postForEntity("/api/auth/register-requests",
                new RegistrationRequestCreateRequest("Zeynep", "Kaya", email), Void.class).getStatusCode())
                .isEqualTo(HttpStatus.ACCEPTED);
        RegistrationRequest request = registrationRequestRepository.findByEmailIgnoreCaseAndStatusIn(email,
                List.of(RegistrationRequestStatus.PENDING_EMAIL_VERIFICATION)).get(0);
        String key = "registration-request:" + request.getId() + ":created";
        assertThat(notificationCount(admin, key)).as("doğrulanmamış talep yöneticiye düşmez").isZero();

        String rawToken = opaqueTokenGenerator.generate();
        RegistrationVerificationToken token = new RegistrationVerificationToken();
        token.setRegistrationRequest(request);
        token.setTokenHash(opaqueTokenGenerator.hash(rawToken));
        token.setExpiresAt(Instant.now().plus(1, ChronoUnit.DAYS));
        registrationVerificationTokenRepository.save(token);
        assertThat(restTemplate().postForEntity("/api/auth/register-requests/verify-email",
                new VerifyEmailRequest(rawToken, "Chosen-Pass123!", "Chosen-Pass123!"), Void.class).getStatusCode())
                .isEqualTo(HttpStatus.NO_CONTENT);

        assertThat(notificationCount(admin, key)).isEqualTo(1);
        assertThat(notificationCount(parent, key)).isZero();
        Map<String, Object> r = row(admin, key);
        assertThat(r.get("category")).isEqualTo("REQUESTS");
        assertThat(r.get("link")).isEqualTo("/kayit-talepleri");
        assertThat((String) r.get("body")).contains("Zeynep Kaya");
    }
}
