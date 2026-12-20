package com.okulservisi.backend.push.dto.response;

import java.time.Instant;

/** docs/API.md §29 {@code POST /api/push/subscriptions} yanıtı (anahtarlar geri döndürülmez). */
public record PushSubscriptionResponse(Long id, String endpoint, String userAgent, Instant createdAt) {
}
