package com.okulservisi.backend.notification.dto.response;

import com.okulservisi.backend.notification.entity.NotificationCategory;
import com.okulservisi.backend.notification.entity.NotificationChannel;
import java.time.Instant;

/** docs/API.md "15. Bildirim" + §28 — {@code GET /api/notifications} liste öğesi ({@code category}, {@code link} V25). */
public record NotificationResponse(
        Long id,
        Long recipientUserId,
        NotificationChannel channel,
        String title,
        String body,
        boolean read,
        Instant createdAt,
        NotificationCategory category,
        String link) {

    /** Eski (V25 öncesi) imza: kategori {@code OTHER}, bağlantı yok. */
    public NotificationResponse(Long id, Long recipientUserId, NotificationChannel channel, String title, String body,
            boolean read, Instant createdAt) {
        this(id, recipientUserId, channel, title, body, read, createdAt, NotificationCategory.OTHER, null);
    }
}
