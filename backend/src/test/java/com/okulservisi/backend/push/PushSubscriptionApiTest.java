package com.okulservisi.backend.push;

import static org.assertj.core.api.Assertions.assertThat;

import com.okulservisi.backend.notification.entity.Notification;
import com.okulservisi.backend.notification.entity.NotificationCategory;
import com.okulservisi.backend.notification.entity.NotificationChannel;
import com.okulservisi.backend.push.service.PushDispatcher;
import com.okulservisi.backend.support.AbstractOperationsTest;
import com.okulservisi.backend.support.PushTestKeys;
import com.okulservisi.backend.user.entity.Role;
import com.okulservisi.backend.user.entity.User;
import java.util.ArrayList;
import java.util.LinkedHashMap;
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
 * Sprint 9 — docs/API.md §29 (V26): {@code /api/push/config} (VAPID tanımsız → kapalı), abonelik kaydı/silme,
 * endpoint izin listesi ve anahtar doğrulaması, kullanıcı başına 10 sınırı, {@code /api/notification-preferences}.
 * Test profilinde VAPID anahtarı YOKTUR (varsayılan bağlam) — push kapalıdır; gönderim testleri
 * {@link PushDispatchTest}'te ayrı bağlamla yapılır. Gerçek PostgreSQL (Testcontainers).
 */
class PushSubscriptionApiTest extends AbstractOperationsTest {

    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private PushDispatcher pushDispatcher;

    // ---------------------------------------------------------------- yardımcılar

    private static Map<String, Object> body(String endpoint, String p256dh, String auth, String userAgent) {
        Map<String, Object> keys = new LinkedHashMap<>();
        keys.put("p256dh", p256dh);
        keys.put("auth", auth);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("endpoint", endpoint);
        body.put("keys", keys);
        if (userAgent != null) {
            body.put("userAgent", userAgent);
        }
        return body;
    }

    private static Map<String, Object> validBody(String endpoint) {
        return body(endpoint, PushTestKeys.p256dh(), PushTestKeys.auth(), "JUnit/1.0");
    }

    @SuppressWarnings("rawtypes")
    private ResponseEntity<Map> subscribe(User user, Object body) {
        return restTemplate().exchange("/api/push/subscriptions", HttpMethod.POST,
                new HttpEntity<>(body, user == null ? new HttpHeaders() : auth(user)), Map.class);
    }

    private ResponseEntity<String> unsubscribe(User user, String endpoint) {
        return restTemplate().exchange("/api/push/subscriptions?endpoint={endpoint}", HttpMethod.DELETE,
                new HttpEntity<>(user == null ? new HttpHeaders() : auth(user)), String.class, endpoint);
    }

    private List<Map<String, Object>> subscriptionRows(User user) {
        return jdbcTemplate.queryForList("select id, endpoint, user_id, p256dh, auth, user_agent, failure_count "
                + "from push_subscription where user_id = ? order by id", user.getId());
    }

    private Long ownerOf(String endpoint) {
        List<Long> owners = jdbcTemplate.queryForList("select user_id from push_subscription where endpoint = ?",
                Long.class, endpoint);
        return owners.isEmpty() ? null : owners.get(0);
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private ResponseEntity<List> preferences(User user) {
        return restTemplate().exchange("/api/notification-preferences", HttpMethod.GET,
                new HttpEntity<>(user == null ? new HttpHeaders() : auth(user)), List.class);
    }

    private static Map<String, Object> item(String category, Object pushEnabled) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("category", category);
        item.put("pushEnabled", pushEnabled);
        return item;
    }

    private <T> ResponseEntity<T> putPreferences(User user, Object body, Class<T> type) {
        return restTemplate().exchange("/api/notification-preferences", HttpMethod.PUT,
                new HttpEntity<>(body, user == null ? new HttpHeaders() : auth(user)), type);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> pref(List<?> list, String category) {
        return (Map<String, Object>) list.stream()
                .filter(p -> category.equals(((Map<String, Object>) p).get("category"))).findFirst().orElseThrow();
    }

    // ---------------------------------------------------------------- config

    @Test
    @SuppressWarnings("rawtypes")
    void config_withoutVapidKeys_isDisabledWithNullKey_forEveryRole() {
        for (Role role : Role.values()) {
            ResponseEntity<Map> response = restTemplate().exchange("/api/push/config", HttpMethod.GET,
                    new HttpEntity<>(auth(user(role))), Map.class);
            assertThat(response.getStatusCode()).as(role.name()).isEqualTo(HttpStatus.OK);
            assertThat(response.getBody()).containsEntry("enabled", false).containsKey("publicKey");
            assertThat(response.getBody().get("publicKey")).isNull();
        }
    }

    @Test
    void anonymous_isRejectedEverywhere() {
        assertThat(restTemplate().exchange("/api/push/config", HttpMethod.GET, HttpEntity.EMPTY, String.class)
                .getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(subscribe(null, validBody(PushTestKeys.fcmEndpoint())).getStatusCode())
                .isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(unsubscribe(null, PushTestKeys.fcmEndpoint()).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(restTemplate().exchange("/api/notification-preferences", HttpMethod.GET, HttpEntity.EMPTY,
                String.class).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(putPreferences(null, Map.of("items", List.of(item("APPROACH", false))), String.class)
                .getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void dispatch_whenPushDisabled_isNoOp() {
        User parent = user(Role.PARENT);
        assertThat(subscribe(parent, validBody(PushTestKeys.fcmEndpoint())).getStatusCode())
                .isEqualTo(HttpStatus.CREATED);
        Notification n = new Notification();
        n.setRecipient(parent);
        n.setChannel(NotificationChannel.IN_APP);
        n.setTitle("t");
        n.setBody("b");
        n.setCategory(NotificationCategory.OPERATIONS);
        n = notificationRepository.save(n);

        assertThat(pushDispatcher.dispatch(List.of(n.getId()))).isEqualTo(PushDispatcher.DispatchResult.EMPTY);
        assertThat(pushDispatcher.dispatch(List.of())).isEqualTo(PushDispatcher.DispatchResult.EMPTY);
        assertThat(pushDispatcher.dispatch(null)).isEqualTo(PushDispatcher.DispatchResult.EMPTY);
        assertThat(subscriptionRows(parent)).singleElement()
                .satisfies(r -> assertThat(r.get("failure_count")).isEqualTo(0));
    }

    // ---------------------------------------------------------------- subscribe

    @Test
    @SuppressWarnings("rawtypes")
    void subscribe_new201_thenSame200_keysRefreshed_keysNeverReturned() {
        User parent = user(Role.PARENT);
        String endpoint = PushTestKeys.fcmEndpoint();
        Map<String, Object> first = validBody(endpoint);

        ResponseEntity<Map> created = subscribe(parent, first);
        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(created.getBody()).containsOnlyKeys("id", "endpoint", "userAgent", "createdAt");
        assertThat(created.getBody()).containsEntry("endpoint", endpoint).containsEntry("userAgent", "JUnit/1.0");
        assertThat(created.getBody().get("createdAt")).isNotNull();
        long id = ((Number) created.getBody().get("id")).longValue();

        String newP256dh = PushTestKeys.p256dh();
        String newAuth = PushTestKeys.auth();
        ResponseEntity<Map> again = subscribe(parent, body(endpoint, newP256dh, newAuth, null));
        assertThat(again.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(((Number) again.getBody().get("id")).longValue()).isEqualTo(id);
        assertThat(again.getBody().get("userAgent")).isNull();

        List<Map<String, Object>> rows = subscriptionRows(parent);
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).get("p256dh")).isEqualTo(newP256dh);
        assertThat(rows.get(0).get("auth")).isEqualTo(newAuth);
    }

    @Test
    @SuppressWarnings("rawtypes")
    void subscribe_longUserAgentTruncatedTo300() {
        User user = user(Role.DRIVER);
        Map<String, Object> b = body(PushTestKeys.fcmEndpoint(), PushTestKeys.p256dh(), PushTestKeys.auth(),
                "U".repeat(500));
        ResponseEntity<Map> created = subscribe(user, b);
        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat((String) created.getBody().get("userAgent")).hasSize(300);
    }

    @Test
    void subscribe_sameEndpointByAnotherUser_isReassigned_andOldOwnerCannotDeleteIt() {
        User first = user(Role.PARENT);
        User second = user(Role.HOSTESS);
        User attacker = user(Role.STUDENT);
        String endpoint = PushTestKeys.fcmEndpoint();
        Map<String, Object> browserBody = validBody(endpoint);
        assertThat(subscribe(first, browserBody).getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(ownerOf(endpoint)).isEqualTo(first.getId());

        // Anahtarları bilmeyen başka hesap endpoint'i ele geçiremez (aynı tarayıcı aboneliği değil).
        assertThat(subscribe(attacker, validBody(endpoint)).getStatusCode())
                .as("farklı anahtarla başka kullanıcının endpoint'i → 409").isEqualTo(HttpStatus.CONFLICT);
        assertThat(ownerOf(endpoint)).isEqualTo(first.getId());

        // Aynı tarayıcıda hesap değişimi: aynı endpoint + aynı anahtarlar → taşınır.
        assertThat(subscribe(second, browserBody).getStatusCode())
                .as("var olan endpoint, aynı anahtarlar → 200 (taşındı)").isEqualTo(HttpStatus.OK);
        assertThat(ownerOf(endpoint)).isEqualTo(second.getId());
        assertThat(subscriptionRows(first)).isEmpty();

        assertThat(unsubscribe(first, endpoint).getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(ownerOf(endpoint)).as("eski sahibi silemez").isEqualTo(second.getId());
    }

    @Test
    void subscribe_maxTenPerUser_oldestRemoved() {
        User user = user(Role.PARENT);
        List<String> endpoints = new ArrayList<>();
        for (int i = 0; i < 11; i++) {
            String endpoint = PushTestKeys.fcmEndpoint();
            endpoints.add(endpoint);
            assertThat(subscribe(user, validBody(endpoint)).getStatusCode()).isEqualTo(HttpStatus.CREATED);
        }
        List<String> stored = subscriptionRows(user).stream().map(r -> (String) r.get("endpoint")).toList();
        assertThat(stored).hasSize(10).doesNotContain(endpoints.get(0))
                .containsExactlyInAnyOrderElementsOf(endpoints.subList(1, 11));

        // Var olan (en eski kalan) yeniden kaydedilirse en yeni olur; bir sonraki yeni kayıt sıradaki en eskiyi siler.
        assertThat(subscribe(user, validBody(endpoints.get(1))).getStatusCode()).isEqualTo(HttpStatus.OK);
        String twelfth = PushTestKeys.fcmEndpoint();
        assertThat(subscribe(user, validBody(twelfth)).getStatusCode()).isEqualTo(HttpStatus.CREATED);
        List<String> after = subscriptionRows(user).stream().map(r -> (String) r.get("endpoint")).toList();
        assertThat(after).hasSize(10).contains(endpoints.get(1), twelfth).doesNotContain(endpoints.get(2));
    }

    @Test
    void subscribe_limitIsPerUser_otherUsersUntouched() {
        User a = user(Role.PARENT);
        User b = user(Role.PARENT);
        String bEndpoint = PushTestKeys.fcmEndpoint();
        assertThat(subscribe(b, validBody(bEndpoint)).getStatusCode()).isEqualTo(HttpStatus.CREATED);
        for (int i = 0; i < 12; i++) {
            subscribe(a, validBody(PushTestKeys.fcmEndpoint()));
        }
        assertThat(subscriptionRows(a)).hasSize(10);
        assertThat(subscriptionRows(b)).hasSize(1);
        assertThat(ownerOf(bEndpoint)).isEqualTo(b.getId());
    }

    @Test
    void subscribe_invalidEndpoints_400_nothingStored() {
        User user = user(Role.PARENT);
        String suffix = "/fcm/send/" + UUID.randomUUID();
        List<String> bad = List.of(
                "http://fcm.googleapis.com" + suffix,
                "https://127.0.0.1" + suffix,
                "https://[::1]" + suffix,
                "https://localhost" + suffix,
                "https://fcm.googleapis.com:8443" + suffix,
                "https://evil.fcm.googleapis.com" + suffix,
                "https://fcm.googleapis.com.evil.test" + suffix,
                "https://user@fcm.googleapis.com" + suffix,
                "https://example.com" + suffix,
                "https://fcm.googleapis.com/" + "a".repeat(2048),
                "",
                "  ");
        for (String endpoint : bad) {
            assertThat(subscribe(user, validBody(endpoint)).getStatusCode()).as(endpoint)
                    .isEqualTo(HttpStatus.BAD_REQUEST);
        }
        assertThat(subscriptionRows(user)).isEmpty();
    }

    @Test
    void subscribe_invalidKeys_400() {
        User user = user(Role.PARENT);
        byte[] wrongPrefix = new byte[65];
        wrongPrefix[0] = 0x02;
        List<Map<String, Object>> bad = List.of(
                body(PushTestKeys.fcmEndpoint(), PushTestKeys.b64url(new byte[64]), PushTestKeys.auth(), null),
                body(PushTestKeys.fcmEndpoint(), PushTestKeys.b64url(wrongPrefix), PushTestKeys.auth(), null),
                body(PushTestKeys.fcmEndpoint(), "***not base64***", PushTestKeys.auth(), null),
                body(PushTestKeys.fcmEndpoint(), "", PushTestKeys.auth(), null),
                body(PushTestKeys.fcmEndpoint(), PushTestKeys.p256dh(), PushTestKeys.b64url(new byte[15]), null),
                body(PushTestKeys.fcmEndpoint(), PushTestKeys.p256dh(), PushTestKeys.b64url(new byte[17]), null),
                body(PushTestKeys.fcmEndpoint(), PushTestKeys.p256dh(), "!!", null),
                body(PushTestKeys.fcmEndpoint(), PushTestKeys.p256dh(), "", null),
                body(PushTestKeys.fcmEndpoint(), PushTestKeys.p256dh(), "a".repeat(101), null),
                body(PushTestKeys.fcmEndpoint(), "a".repeat(201), PushTestKeys.auth(), null));
        for (Map<String, Object> b : bad) {
            assertThat(subscribe(user, b).getStatusCode()).as(String.valueOf(b.get("keys")))
                    .isEqualTo(HttpStatus.BAD_REQUEST);
        }
        Map<String, Object> noKeys = new LinkedHashMap<>();
        noKeys.put("endpoint", PushTestKeys.fcmEndpoint());
        assertThat(subscribe(user, noKeys).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(subscribe(user, Map.of()).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(subscriptionRows(user)).isEmpty();
    }

    // ---------------------------------------------------------------- unsubscribe

    @Test
    void unsubscribe_ownOnly_missingIs204() {
        User me = user(Role.PARENT);
        User other = user(Role.PARENT);
        String mine = PushTestKeys.fcmEndpoint();
        String mineToo = PushTestKeys.fcmEndpoint();
        String theirs = PushTestKeys.fcmEndpoint();
        subscribe(me, validBody(mine));
        subscribe(me, validBody(mineToo));
        subscribe(other, validBody(theirs));

        assertThat(unsubscribe(me, theirs).getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(ownerOf(theirs)).as("başkasının aboneliği dokunulmaz").isEqualTo(other.getId());

        assertThat(unsubscribe(me, mine).getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(ownerOf(mine)).isNull();
        assertThat(ownerOf(mineToo)).isEqualTo(me.getId());

        assertThat(unsubscribe(me, mine).getStatusCode()).as("tekrar silme").isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(unsubscribe(me, PushTestKeys.fcmEndpoint()).getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
    }

    // ---------------------------------------------------------------- preferences

    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void preferences_defaultList_allEnabled_operationsLocked_otherExcluded() {
        ResponseEntity<List> response = preferences(user(Role.STUDENT));
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        List<Map<String, Object>> list = response.getBody();
        List<String> expected = new ArrayList<>();
        for (NotificationCategory c : NotificationCategory.values()) {
            if (c != NotificationCategory.OTHER) {
                expected.add(c.name());
            }
        }
        assertThat(list).hasSize(7);
        assertThat(list.stream().map(p -> (String) p.get("category")).toList())
                .containsExactlyElementsOf(expected).doesNotContain("OTHER");
        assertThat(list).allSatisfy(p -> {
            assertThat(p).containsOnlyKeys("category", "pushEnabled", "locked");
            assertThat(p.get("pushEnabled")).isEqualTo(true);
            assertThat(p.get("locked")).isEqualTo("OPERATIONS".equals(p.get("category")));
        });
    }

    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void preferences_putDisablesApproach_persists_perUser_andCanBeReEnabled() {
        User me = user(Role.PARENT);
        User other = user(Role.PARENT);

        ResponseEntity<List> updated = putPreferences(me, Map.of("items",
                List.of(item("APPROACH", false), item("REMINDER", false), item("OPERATIONS", true))), List.class);
        assertThat(updated.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(updated.getBody()).hasSize(7);
        assertThat(pref(updated.getBody(), "APPROACH")).containsEntry("pushEnabled", false);
        assertThat(pref(updated.getBody(), "REMINDER")).containsEntry("pushEnabled", false);
        assertThat(pref(updated.getBody(), "OPERATIONS")).containsEntry("pushEnabled", true)
                .containsEntry("locked", true);
        assertThat(pref(updated.getBody(), "TRIP_STATUS")).containsEntry("pushEnabled", true);

        List<?> reread = preferences(me).getBody();
        assertThat(pref(reread, "APPROACH")).containsEntry("pushEnabled", false);
        assertThat(pref(reread, "REMINDER")).containsEntry("pushEnabled", false);
        assertThat(pref(preferences(other).getBody(), "APPROACH")).containsEntry("pushEnabled", true);
        assertThat(jdbcTemplate.queryForObject("select count(*) from notification_preference where user_id = ? "
                + "and category = 'OPERATIONS'", Long.class, me.getId())).as("OPERATIONS satırı yazılmaz").isZero();

        putPreferences(me, Map.of("items", List.of(item("APPROACH", true))), List.class);
        List<?> after = preferences(me).getBody();
        assertThat(pref(after, "APPROACH")).containsEntry("pushEnabled", true);
        assertThat(pref(after, "REMINDER")).as("listede olmayan değişmez").containsEntry("pushEnabled", false);
    }

    @Test
    void preferences_invalidRequests_400_andNothingPersisted() {
        User me = user(Role.DRIVER);
        List<Object> bad = List.of(
                Map.of("items", List.of(item("OPERATIONS", false))),
                Map.of("items", List.of(item("APPROACH", false), item("OPERATIONS", false))),
                Map.of("items", List.of(item("OTHER", true))),
                Map.of("items", List.of(item("OTHER", false))),
                Map.of("items", List.of(item("NOPE", false))),
                Map.of("items", List.of(item("approach", false))),
                Map.of("items", List.of(item("", false))),
                Map.of("items", List.of(item("APPROACH", null))),
                Map.of());
        for (Object b : bad) {
            assertThat(putPreferences(me, b, String.class).getStatusCode()).as(String.valueOf(b))
                    .isEqualTo(HttpStatus.BAD_REQUEST);
        }
        assertThat(jdbcTemplate.queryForObject("select count(*) from notification_preference where user_id = ?",
                Long.class, me.getId())).as("400 isteklerinden hiçbiri yazılmamalı (tek işlem)").isZero();
    }
}
