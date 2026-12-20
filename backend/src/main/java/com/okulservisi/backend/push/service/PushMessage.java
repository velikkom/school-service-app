package com.okulservisi.backend.push.service;

/**
 * Tek bir aboneliğe gidecek anlık bildirim. {@code payload} şifrelenmemiş JSON'dur
 * ({@code {id,title,body,category,link}}); şifreleme {@link PushGateway} uygulamasının işidir.
 *
 * @param subscriptionId {@code push_subscription.id}
 * @param ttlSeconds     {@code TTL} başlığı (saniye)
 * @param highUrgency    {@code true} → {@code Urgency: high}, aksi halde {@code normal}
 */
public record PushMessage(Long subscriptionId, Long userId, Long notificationId, String endpoint, String p256dh,
        String auth, String payload, long ttlSeconds, boolean highUrgency) {
}
