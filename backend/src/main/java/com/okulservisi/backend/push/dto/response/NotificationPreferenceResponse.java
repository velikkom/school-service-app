package com.okulservisi.backend.push.dto.response;

import com.okulservisi.backend.notification.entity.NotificationCategory;

/** docs/API.md §29 — {@code { category, pushEnabled, locked }}. */
public record NotificationPreferenceResponse(NotificationCategory category, boolean pushEnabled, boolean locked) {
}
