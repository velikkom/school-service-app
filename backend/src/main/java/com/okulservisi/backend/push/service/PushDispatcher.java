package com.okulservisi.backend.push.service;

import com.okulservisi.backend.notification.entity.NotificationCategory;
import com.okulservisi.backend.notification.repository.NotificationRepository;
import com.okulservisi.backend.notification.repository.NotificationRepository.PushNotificationView;
import com.okulservisi.backend.push.entity.NotificationPreference;
import com.okulservisi.backend.push.entity.PushSubscription;
import com.okulservisi.backend.push.repository.NotificationPreferenceRepository;
import com.okulservisi.backend.push.repository.PushSubscriptionRepository;
import java.io.IOException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

/**
 * docs/API.md §29 — yeni yazılmış IN_APP bildirimlerini alıcıların Web Push aboneliklerine gönderir.
 *
 * <p>Bildirimler, alıcıların kapalı tercihleri ve abonelikleri olay başına TOPLU okunur. {@code OPERATIONS}
 * her zaman gönderilir; tercih kaydı yoksa kategori açıktır; {@code OTHER} tercihe tabi değildir. Push servisi
 * {@code 404}/{@code 410} dönerse abonelik silinir; diğer yanıtlar/hatalar loglanır ve {@code failure_count}
 * artar; başarıda {@code last_success_at} yazılır ve sayaç sıfırlanır. Hiçbir hata çağırana yansımaz.
 *
 * <p>{@link #dispatch(List)} senkrondur (testler doğrudan çağırabilir); üretimde commit sonrası asenkron
 * {@code PushNotificationListener} çağırır.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PushDispatcher {

    static final long TTL_SHORT_SECONDS = 15 * 60;
    static final long TTL_LONG_SECONDS = 24 * 60 * 60;
    private static final int MAX_TITLE = 200;
    private static final int MAX_BODY = 1000;

    private final PushSettings pushSettings;
    private final PushGateway pushGateway;
    private final NotificationRepository notificationRepository;
    private final NotificationPreferenceRepository preferenceRepository;
    private final PushSubscriptionRepository subscriptionRepository;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    /** Sonuç özeti (log/test için). */
    public record DispatchResult(int attempted, int succeeded, int removed, int failed) {
        public static final DispatchResult EMPTY = new DispatchResult(0, 0, 0, 0);
    }

    public DispatchResult dispatch(Collection<Long> notificationIds) {
        if (!pushSettings.isEnabled() || notificationIds == null || notificationIds.isEmpty()) {
            return DispatchResult.EMPTY;
        }
        List<PushNotificationView> notifications =
                notificationRepository.findInAppForPush(new LinkedHashSet<>(notificationIds));
        if (notifications.isEmpty()) {
            return DispatchResult.EMPTY;
        }
        Set<Long> recipientIds = new HashSet<>();
        for (PushNotificationView n : notifications) {
            recipientIds.add(n.getRecipientId());
        }

        Set<String> disabled = new HashSet<>();
        for (NotificationPreference p : preferenceRepository.findByUserIdInAndPushEnabledFalse(recipientIds)) {
            disabled.add(prefKey(p.getUserId(), p.getCategory()));
        }
        Map<Long, List<PushSubscription>> subscriptionsByUser = new LinkedHashMap<>();
        for (PushSubscription s : subscriptionRepository.findByUserIdIn(recipientIds)) {
            subscriptionsByUser.computeIfAbsent(s.getUserId(), k -> new ArrayList<>()).add(s);
        }
        if (subscriptionsByUser.isEmpty()) {
            return DispatchResult.EMPTY;
        }

        int attempted = 0;
        int succeeded = 0;
        int removed = 0;
        int failed = 0;
        Set<Long> removedSubscriptions = new HashSet<>();
        for (PushNotificationView n : notifications) {
            NotificationCategory category = n.getCategory() == null ? NotificationCategory.OTHER : n.getCategory();
            if (category != NotificationCategory.OPERATIONS
                    && disabled.contains(prefKey(n.getRecipientId(), category))) {
                continue;
            }
            List<PushSubscription> subscriptions = subscriptionsByUser.get(n.getRecipientId());
            if (subscriptions == null) {
                continue;
            }
            String payload = payload(n, category);
            long ttl = isTimeSensitive(category) ? TTL_SHORT_SECONDS : TTL_LONG_SECONDS;
            boolean high = isTimeSensitive(category) || category == NotificationCategory.ATTENDANCE;
            for (PushSubscription s : subscriptions) {
                if (removedSubscriptions.contains(s.getId())) {
                    continue;
                }
                attempted++;
                PushMessage message = new PushMessage(s.getId(), s.getUserId(), n.getId(), s.getEndpoint(),
                        s.getP256dh(), s.getAuth(), payload, ttl, high);
                switch (sendOne(message)) {
                    case SUCCESS -> succeeded++;
                    case GONE -> {
                        removed++;
                        removedSubscriptions.add(s.getId());
                    }
                    case FAILED -> failed++;
                }
            }
        }
        if (attempted > 0) {
            log.debug("Web Push: {} bildirim, {} deneme, {} başarılı, {} silinen abonelik, {} hata",
                    notifications.size(), attempted, succeeded, removed, failed);
        }
        return new DispatchResult(attempted, succeeded, removed, failed);
    }

    private enum Outcome { SUCCESS, GONE, FAILED }

    private Outcome sendOne(PushMessage message) {
        try {
            int status = pushGateway.send(message);
            if (status >= 200 && status < 300) {
                subscriptionRepository.markSuccess(message.subscriptionId(), clock.instant());
                return Outcome.SUCCESS;
            }
            if (status == 404 || status == 410) {
                subscriptionRepository.deleteByIdIfExists(message.subscriptionId());
                log.info("Web Push aboneliği geçersiz (HTTP {}), silindi: subscriptionId={}", status,
                        message.subscriptionId());
                return Outcome.GONE;
            }
            log.warn("Web Push gönderimi başarısız: HTTP {} subscriptionId={} notificationId={}", status,
                    message.subscriptionId(), message.notificationId());
        } catch (IOException | RuntimeException ex) {
            log.warn("Web Push gönderimi başarısız: {} subscriptionId={} notificationId={}",
                    ex.getClass().getSimpleName(), message.subscriptionId(), message.notificationId());
        }
        try {
            subscriptionRepository.incrementFailure(message.subscriptionId());
        } catch (RuntimeException ex) {
            log.warn("Web Push hata sayacı güncellenemedi: subscriptionId={}", message.subscriptionId());
        }
        return Outcome.FAILED;
    }

    private String payload(PushNotificationView n, NotificationCategory category) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("id", n.getId());
        body.put("title", truncate(n.getTitle(), MAX_TITLE));
        body.put("body", truncate(n.getBody(), MAX_BODY));
        body.put("category", category.name());
        body.put("link", n.getLink());
        return objectMapper.writeValueAsString(body);
    }

    static boolean isTimeSensitive(NotificationCategory category) {
        return category == NotificationCategory.APPROACH || category == NotificationCategory.TRIP_STATUS;
    }

    private static String truncate(String value, int max) {
        if (value == null || value.length() <= max) {
            return value;
        }
        return value.substring(0, max - 1) + "…";
    }

    private static String prefKey(Long userId, NotificationCategory category) {
        return userId + ":" + category.name();
    }
}
