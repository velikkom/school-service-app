package com.okulservisi.backend.push;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.okulservisi.backend.notification.dto.request.NotificationBroadcastRequest;
import com.okulservisi.backend.notification.entity.Notification;
import com.okulservisi.backend.notification.entity.NotificationCategory;
import com.okulservisi.backend.notification.entity.NotificationChannel;
import com.okulservisi.backend.notification.service.OperationalNotificationService;
import com.okulservisi.backend.push.service.PushDispatcher;
import com.okulservisi.backend.push.service.PushDispatcher.DispatchResult;
import com.okulservisi.backend.push.service.PushGateway;
import com.okulservisi.backend.push.service.PushMessage;
import com.okulservisi.backend.route.entity.RouteDirection;
import com.okulservisi.backend.support.AbstractOperationsTest;
import com.okulservisi.backend.support.PushTestKeys;
import com.okulservisi.backend.trip.dto.response.TripResponse;
import com.okulservisi.backend.user.entity.Role;
import com.okulservisi.backend.user.entity.User;
import java.io.IOException;
import java.time.Duration;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

/**
 * Sprint 9 — docs/API.md §29 gönderim tarafı. Bu sınıf GERÇEK, rastgele üretilmiş bir P-256 VAPID çiftiyle
 * (push AÇIK) ayrı bir Spring bağlamında çalışır; push servisine giden HTTP yerine {@link RecordingPushGateway}
 * ({@code @Primary} test bean'i) mesajları kaydeder ve endpoint bazında yanıt/hata üretir.
 *
 * <p>Asenkron yol (commit sonrası {@code PushNotificationListener}) Awaitility ile beklenir; ayrıntılı
 * kurallar (tercih, TTL/öncelik, 404/410/500/IOException) {@link PushDispatcher#dispatch} doğrudan çağrılarak
 * doğrulanır — bu testlerde bildirimler repository ile yazılır (olay yayınlanmaz, asenkron gönderim karışmaz).
 * Her test kendi kullanıcı/endpoint'lerini üretir; kayıtlar endpoint'e göre süzülür.
 */
class PushDispatchTest extends AbstractOperationsTest {

    private static final String[] VAPID = PushTestKeys.vapidPair();
    private static final Duration ASYNC_TIMEOUT = Duration.ofSeconds(10);

    @DynamicPropertySource
    static void vapid(DynamicPropertyRegistry registry) {
        registry.add("app.push.vapid.public-key", () -> VAPID[0]);
        registry.add("app.push.vapid.private-key", () -> VAPID[1]);
        registry.add("app.push.vapid.subject", () -> "mailto:push-test@example.test");
    }

    /** Push servisi yerine geçen kaydedici: endpoint → HTTP durum kodu ya da fırlatılacak IOException. */
    static class RecordingPushGateway implements PushGateway {
        final Queue<PushMessage> sent = new ConcurrentLinkedQueue<>();
        final Map<String, Object> behaviour = new ConcurrentHashMap<>();

        @Override
        public int send(PushMessage message) throws IOException {
            sent.add(message);
            Object b = behaviour.get(message.endpoint());
            if (b instanceof IOException ex) {
                throw ex;
            }
            if (b instanceof RuntimeException ex) {
                throw ex;
            }
            return b instanceof Integer status ? status : 201;
        }

        List<PushMessage> to(String endpoint) {
            return sent.stream().filter(m -> m.endpoint().equals(endpoint)).toList();
        }
    }

    @TestConfiguration
    static class GatewayConfig {
        @Bean
        @Primary
        RecordingPushGateway recordingPushGateway() {
            return new RecordingPushGateway();
        }
    }

    @Autowired private RecordingPushGateway gateway;
    @Autowired private PushDispatcher pushDispatcher;
    @Autowired private OperationalNotificationService operationalNotificationService;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private ObjectMapper objectMapper;

    // ---------------------------------------------------------------- yardımcılar

    private String subscribe(User user) {
        String endpoint = PushTestKeys.fcmEndpoint();
        Map<String, Object> keys = new LinkedHashMap<>();
        keys.put("p256dh", PushTestKeys.p256dh());
        keys.put("auth", PushTestKeys.auth());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("endpoint", endpoint);
        body.put("keys", keys);
        ResponseEntity<String> response = restTemplate().exchange("/api/push/subscriptions", HttpMethod.POST,
                new HttpEntity<>(body, auth(user)), String.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        return endpoint;
    }

    private void setPreference(User user, NotificationCategory category, boolean enabled) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("category", category.name());
        item.put("pushEnabled", enabled);
        ResponseEntity<String> response = restTemplate().exchange("/api/notification-preferences", HttpMethod.PUT,
                new HttpEntity<>(Map.of("items", List.of(item)), auth(user)), String.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    private Notification saveInApp(User recipient, NotificationCategory category, String link) {
        return save(recipient, NotificationChannel.IN_APP, category, link);
    }

    private Notification save(User recipient, NotificationChannel channel, NotificationCategory category,
            String link) {
        Notification n = new Notification();
        n.setRecipient(recipient);
        n.setChannel(channel);
        n.setTitle("Başlık " + UUID.randomUUID().toString().substring(0, 8));
        n.setBody("Gövde metni");
        n.setRead(false);
        if (category != null) {
            n.setCategory(category);
        }
        n.setLink(link);
        return notificationRepository.save(n);
    }

    private Map<String, Object> subscriptionRow(String endpoint) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "select id, user_id, failure_count, last_success_at from push_subscription where endpoint = ?",
                endpoint);
        return rows.isEmpty() ? null : rows.get(0);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> payload(PushMessage message) {
        return objectMapper.readValue(message.payload(), Map.class);
    }

    private TransactionTemplate tx() {
        return new TransactionTemplate(transactionManager);
    }

    private int notifyInTx(User recipient, NotificationCategory category, String eventKey, boolean rollback) {
        Integer inserted = tx().execute(status -> {
            int n = operationalNotificationService.notify(List.of(recipient), category, "Olay " + eventKey,
                    "Gövde", eventKey, "/servisim");
            if (rollback) {
                status.setRollbackOnly();
            }
            return n;
        });
        return inserted == null ? 0 : inserted;
    }

    // ---------------------------------------------------------------- config

    @Test
    @SuppressWarnings("rawtypes")
    void config_withValidVapidPair_isEnabled_andReturnsPublicKey() {
        ResponseEntity<Map> response = restTemplate().exchange("/api/push/config", HttpMethod.GET,
                new HttpEntity<>(auth(user(Role.PARENT))), Map.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).containsEntry("enabled", true).containsEntry("publicKey", VAPID[0]);
        assertThat(response.getBody()).containsOnlyKeys("enabled", "publicKey");
    }

    // ---------------------------------------------------------------- asenkron yol (gerçek iş olayları)

    @Test
    void tripStart_pushesOncePerSubscription_afterCommit_withPayloadTtlAndUrgency() {
        Scenario s = scenario(RouteDirection.MORNING, LocalDate.of(2026, 11, 11));
        String parentPhone = subscribe(s.parentUser);
        String parentLaptop = subscribe(s.parentUser);
        String studentPhone = subscribe(s.studentUser);
        String driverPhone = subscribe(s.driver.getUser());

        ResponseEntity<TripResponse> started = restTemplate().exchange("/api/trips/" + s.trip.id() + "/start",
                HttpMethod.POST, new HttpEntity<>(null, auth(s.driver.getUser())), TripResponse.class);
        assertThat(started.getStatusCode()).isEqualTo(HttpStatus.OK);

        String key = "trip:" + s.trip.id() + ":started";
        Long notificationId = jdbcTemplate.queryForObject("select id from notification where recipient_user_id = ? "
                + "and event_key = ? and channel = 'IN_APP'", Long.class, s.parentUser.getId(), key);

        await().atMost(ASYNC_TIMEOUT).untilAsserted(() -> {
            assertThat(gateway.to(parentPhone)).hasSize(1);
            assertThat(gateway.to(parentLaptop)).hasSize(1);
            assertThat(gateway.to(studentPhone)).hasSize(1);
            assertThat(subscriptionRow(parentPhone).get("last_success_at")).isNotNull();
            assertThat(subscriptionRow(parentLaptop).get("last_success_at")).isNotNull();
        });

        PushMessage m = gateway.to(parentPhone).get(0);
        assertThat(m.notificationId()).isEqualTo(notificationId);
        assertThat(m.userId()).isEqualTo(s.parentUser.getId());
        assertThat(m.ttlSeconds()).isEqualTo(15 * 60);
        assertThat(m.highUrgency()).isTrue();
        Map<String, Object> payload = payload(m);
        assertThat(payload).containsOnlyKeys("id", "title", "body", "category", "link");
        assertThat(((Number) payload.get("id")).longValue()).isEqualTo(notificationId);
        assertThat(payload).containsEntry("title", "Servis yola çıktı").containsEntry("category", "TRIP_STATUS")
                .containsEntry("link", "/servisim");
        assertThat((String) payload.get("body")).contains(s.student.getFullName());
        assertThat(m.payload()).doesNotContainIgnoringCase("latitude").doesNotContainIgnoringCase("address");
        assertThat(m.p256dh()).isNotBlank();
        assertThat(m.auth()).isNotBlank();

        // Şoför bu olayın alıcısı değil → push yok.
        assertThat(gateway.to(driverPhone)).isEmpty();
        assertThat(subscriptionRow(parentPhone).get("failure_count")).isEqualTo(0);

        // Tekrar başlatma 409 → yeni bildirim/push yok.
        assertThat(restTemplate().exchange("/api/trips/" + s.trip.id() + "/start", HttpMethod.POST,
                new HttpEntity<>(null, auth(s.hostess.getUser())), String.class).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);
        String sentinelKey = "test:sentinel:" + UUID.randomUUID();
        notifyInTx(s.parentUser, NotificationCategory.OPERATIONS, sentinelKey, false);
        await().atMost(ASYNC_TIMEOUT).until(() -> gateway.to(parentPhone).size() == 2);
        assertThat(gateway.to(parentPhone)).extracting(PushMessage::notificationId).doesNotHaveDuplicates();
    }

    @Test
    void duplicateEventKey_isNotPushedTwice() throws InterruptedException {
        User parent = user(Role.PARENT);
        String endpoint = subscribe(parent);
        String key = "test:dup:" + UUID.randomUUID();

        assertThat(notifyInTx(parent, NotificationCategory.APPROACH, key, false)).isEqualTo(1);
        await().atMost(ASYNC_TIMEOUT).until(() -> gateway.to(endpoint).size() == 1);

        assertThat(notifyInTx(parent, NotificationCategory.APPROACH, key, false))
                .as("ON CONFLICT DO NOTHING: ikinci kez yazılmaz").isZero();
        // Ayrı anahtarlı bir "işaret" bildirimi; o geldiğinde tekrar engellenen olay için push olmadığı görülür.
        String sentinel = "test:sentinel:" + UUID.randomUUID();
        notifyInTx(parent, NotificationCategory.REMINDER, sentinel, false);
        await().atMost(ASYNC_TIMEOUT).until(() -> gateway.to(endpoint).size() >= 2);
        Thread.sleep(300);
        List<PushMessage> messages = gateway.to(endpoint);
        assertThat(messages).hasSize(2);
        assertThat(messages.stream().map(m -> (String) payload(m).get("category")).toList())
                .containsExactlyInAnyOrder("APPROACH", "REMINDER");
    }

    @Test
    void rolledBackTransaction_sendsNoPush() throws InterruptedException {
        User parent = user(Role.PARENT);
        String endpoint = subscribe(parent);
        String key = "test:rollback:" + UUID.randomUUID();

        assertThat(notifyInTx(parent, NotificationCategory.OPERATIONS, key, true)).isEqualTo(1);
        assertThat(notificationCount(parent, key)).as("geri alındı").isZero();

        String sentinel = "test:sentinel:" + UUID.randomUUID();
        notifyInTx(parent, NotificationCategory.OPERATIONS, sentinel, false);
        await().atMost(ASYNC_TIMEOUT).until(() -> !gateway.to(endpoint).isEmpty());
        Thread.sleep(300);
        assertThat(gateway.to(endpoint)).singleElement()
                .satisfies(m -> assertThat(payload(m).get("title")).isEqualTo("Olay " + sentinel));
    }

    @Test
    void adminBroadcast_announcement_isPushed_withLongTtlAndNormalUrgency() {
        Scenario s = scenario(RouteDirection.AFTERNOON, LocalDate.of(2026, 11, 12));
        String endpoint = subscribe(s.parentUser);
        ResponseEntity<String> response = restTemplate().exchange("/api/notifications/broadcast", HttpMethod.POST,
                new HttpEntity<>(new NotificationBroadcastRequest("Duyuru başlığı", "Yarın tatil", null, null,
                        List.of(s.parent.getId())), auth(s.admin)), String.class);
        assertThat(response.getStatusCode().is2xxSuccessful()).as(response.getBody()).isTrue();

        await().atMost(ASYNC_TIMEOUT).until(() -> gateway.to(endpoint).size() == 1);
        PushMessage m = gateway.to(endpoint).get(0);
        assertThat(m.ttlSeconds()).isEqualTo(24 * 60 * 60);
        assertThat(m.highUrgency()).isFalse();
        assertThat(payload(m)).containsEntry("category", "ANNOUNCEMENT").containsEntry("title", "Duyuru başlığı")
                .containsEntry("body", "Yarın tatil");
        assertThat(payload(m)).containsEntry("link", "/bildirimler");
    }

    // ---------------------------------------------------------------- doğrudan dispatch: kurallar

    @Test
    void dispatch_ttlAndUrgencyPerCategory() {
        User user = user(Role.PARENT);
        String endpoint = subscribe(user);
        Map<NotificationCategory, Long> ids = new LinkedHashMap<>();
        for (NotificationCategory c : NotificationCategory.values()) {
            ids.put(c, saveInApp(user, c, "/bildirimler").getId());
        }

        DispatchResult result = pushDispatcher.dispatch(List.copyOf(ids.values()));
        assertThat(result).isEqualTo(new DispatchResult(ids.size(), ids.size(), 0, 0));

        Map<Long, PushMessage> byNotification = new LinkedHashMap<>();
        gateway.to(endpoint).forEach(m -> byNotification.put(m.notificationId(), m));
        for (Map.Entry<NotificationCategory, Long> e : ids.entrySet()) {
            NotificationCategory c = e.getKey();
            PushMessage m = byNotification.get(e.getValue());
            assertThat(m).as(c.name()).isNotNull();
            boolean shortTtl = c == NotificationCategory.APPROACH || c == NotificationCategory.TRIP_STATUS;
            boolean high = shortTtl || c == NotificationCategory.ATTENDANCE;
            assertThat(m.ttlSeconds()).as(c.name()).isEqualTo(shortTtl ? 900 : 86400);
            assertThat(m.highUrgency()).as(c.name()).isEqualTo(high);
            assertThat(payload(m).get("category")).isEqualTo(c.name());
            assertThat(payload(m).get("link")).isEqualTo("/bildirimler");
        }
    }

    @Test
    void dispatch_respectsDisabledPreference_butOperationsAndOtherAlwaysSent() {
        User user = user(Role.PARENT);
        String endpoint = subscribe(user);
        setPreference(user, NotificationCategory.APPROACH, false);
        setPreference(user, NotificationCategory.ANNOUNCEMENT, false);
        // OPERATIONS API ile kapatılamaz; eski/elle yazılmış bir "kapalı" satır olsa bile gönderilmeli.
        jdbcTemplate.update("insert into notification_preference (user_id, category, push_enabled) values (?, ?, false)",
                user.getId(), "OPERATIONS");

        Notification approach = saveInApp(user, NotificationCategory.APPROACH, null);
        Notification announcement = saveInApp(user, NotificationCategory.ANNOUNCEMENT, null);
        Notification operations = saveInApp(user, NotificationCategory.OPERATIONS, null);
        Notification tripStatus = saveInApp(user, NotificationCategory.TRIP_STATUS, null);
        Notification legacyOther = saveInApp(user, null, null);

        DispatchResult result = pushDispatcher.dispatch(List.of(approach.getId(), announcement.getId(),
                operations.getId(), tripStatus.getId(), legacyOther.getId()));
        assertThat(result).isEqualTo(new DispatchResult(3, 3, 0, 0));
        assertThat(gateway.to(endpoint)).extracting(PushMessage::notificationId)
                .containsExactlyInAnyOrder(operations.getId(), tripStatus.getId(), legacyOther.getId());
        PushMessage other = gateway.to(endpoint).stream()
                .filter(m -> m.notificationId().equals(legacyOther.getId())).findFirst().orElseThrow();
        assertThat(payload(other)).containsEntry("category", "OTHER");
        assertThat(payload(other).get("link")).isNull();
    }

    @Test
    void dispatch_preferenceIsPerRecipient() {
        User muted = user(Role.PARENT);
        User open = user(Role.PARENT);
        String mutedEndpoint = subscribe(muted);
        String openEndpoint = subscribe(open);
        setPreference(muted, NotificationCategory.TRIP_STATUS, false);

        DispatchResult result = pushDispatcher.dispatch(List.of(
                saveInApp(muted, NotificationCategory.TRIP_STATUS, null).getId(),
                saveInApp(open, NotificationCategory.TRIP_STATUS, null).getId()));
        assertThat(result.attempted()).isEqualTo(1);
        assertThat(gateway.to(mutedEndpoint)).isEmpty();
        assertThat(gateway.to(openEndpoint)).hasSize(1);
    }

    @Test
    void dispatch_ignoresEmailChannel_unknownIds_andUsersWithoutSubscription() {
        User subscribed = user(Role.DRIVER);
        User unsubscribed = user(Role.DRIVER);
        String endpoint = subscribe(subscribed);
        Notification email = save(subscribed, NotificationChannel.EMAIL, NotificationCategory.OPERATIONS, null);
        Notification noSub = saveInApp(unsubscribed, NotificationCategory.OPERATIONS, null);

        assertThat(pushDispatcher.dispatch(List.of(email.getId(), noSub.getId(), Long.MAX_VALUE)))
                .isEqualTo(DispatchResult.EMPTY);
        assertThat(gateway.to(endpoint)).isEmpty();
    }

    @Test
    void dispatch_404And410_deleteSubscription_otherSubscriptionsStillServed() {
        User user = user(Role.PARENT);
        String gone404 = subscribe(user);
        String gone410 = subscribe(user);
        String healthy = subscribe(user);
        gateway.behaviour.put(gone404, 404);
        gateway.behaviour.put(gone410, 410);

        Notification first = saveInApp(user, NotificationCategory.OPERATIONS, null);
        Notification second = saveInApp(user, NotificationCategory.OPERATIONS, null);
        DispatchResult result = pushDispatcher.dispatch(List.of(first.getId(), second.getId()));

        assertThat(result).as("silinen abonelik aynı turda ikinci bildirim için denenmez")
                .isEqualTo(new DispatchResult(4, 2, 2, 0));
        assertThat(subscriptionRow(gone404)).isNull();
        assertThat(subscriptionRow(gone410)).isNull();
        assertThat(subscriptionRow(healthy)).isNotNull();
        assertThat(subscriptionRow(healthy).get("last_success_at")).isNotNull();
        assertThat(gateway.to(healthy)).hasSize(2);
        assertThat(gateway.to(gone404)).hasSize(1);
    }

    @Test
    void dispatch_serverErrorAndIoException_incrementFailureCount_keepSubscription_successResetsIt() {
        User user = user(Role.PARENT);
        String serverError = subscribe(user);
        String ioError = subscribe(user);
        String runtimeError = subscribe(user);
        gateway.behaviour.put(serverError, 500);
        gateway.behaviour.put(ioError, new IOException("timeout"));
        gateway.behaviour.put(runtimeError, new IllegalStateException("encrypt failed"));

        DispatchResult first = pushDispatcher.dispatch(List.of(
                saveInApp(user, NotificationCategory.ATTENDANCE, null).getId(),
                saveInApp(user, NotificationCategory.REQUESTS, null).getId()));
        assertThat(first).isEqualTo(new DispatchResult(6, 0, 0, 6));
        for (String endpoint : List.of(serverError, ioError, runtimeError)) {
            Map<String, Object> row = subscriptionRow(endpoint);
            assertThat(row).as(endpoint).isNotNull();
            assertThat(row.get("failure_count")).as(endpoint).isEqualTo(2);
            assertThat(row.get("last_success_at")).isNull();
        }

        gateway.behaviour.remove(serverError);
        DispatchResult second = pushDispatcher.dispatch(List.of(
                saveInApp(user, NotificationCategory.REMINDER, null).getId()));
        assertThat(second).isEqualTo(new DispatchResult(3, 1, 0, 2));
        assertThat(subscriptionRow(serverError).get("failure_count")).as("başarı sayacı sıfırlar").isEqualTo(0);
        assertThat(subscriptionRow(serverError).get("last_success_at")).isNotNull();
        assertThat(subscriptionRow(ioError).get("failure_count")).isEqualTo(3);
    }

    @Test
    void dispatch_longTitleAndBodyTruncated() {
        User user = user(Role.PARENT);
        String endpoint = subscribe(user);
        Notification n = saveInApp(user, NotificationCategory.OPERATIONS, null);
        n.setBody("x".repeat(1500));
        notificationRepository.save(n);

        pushDispatcher.dispatch(List.of(n.getId()));
        Map<String, Object> payload = payload(gateway.to(endpoint).get(0));
        assertThat((String) payload.get("body")).hasSize(1000).endsWith("…");
    }
}
