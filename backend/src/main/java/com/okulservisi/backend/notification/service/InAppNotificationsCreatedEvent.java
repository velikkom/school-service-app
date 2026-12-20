package com.okulservisi.backend.notification.service;

import java.util.List;

/**
 * docs/API.md §29 — bir işlemde YENİ yazılan IN_APP bildirim satırlarının id'leri (tekrar engellenen
 * kayıtlar dahil değildir). İşlem commit olduktan sonra anlık bildirim (Web Push) gönderimini tetikler
 * ({@code PushNotificationListener}). Boş listeyle yayınlanmaz.
 */
public record InAppNotificationsCreatedEvent(List<Long> notificationIds) {

    public InAppNotificationsCreatedEvent {
        notificationIds = List.copyOf(notificationIds);
    }
}
