package com.okulservisi.backend.push.service;

import com.okulservisi.backend.notification.service.InAppNotificationsCreatedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * docs/API.md §29 — IN_APP bildirimleri yazan işlem COMMIT olduktan sonra, işlemden bağımsız bir thread'de
 * ({@code @Async}, {@code BackendApplication#@EnableAsync}) push gönderir. İşlem geri alınırsa hiçbir şey
 * gönderilmez; gönderim hatası iş işlemini etkilemez.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PushNotificationListener {

    private final PushDispatcher pushDispatcher;
    private final PushSettings pushSettings;

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onInAppNotificationsCreated(InAppNotificationsCreatedEvent event) {
        if (!pushSettings.isEnabled()) {
            return;
        }
        try {
            pushDispatcher.dispatch(event.notificationIds());
        } catch (RuntimeException ex) {
            log.warn("Web Push dağıtımı başarısız: {}", ex.getClass().getSimpleName(), ex);
        }
    }
}
