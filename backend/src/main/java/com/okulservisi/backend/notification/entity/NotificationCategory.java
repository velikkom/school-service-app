package com.okulservisi.backend.notification.entity;

/** docs/API.md §28 (V25) — bildirim kategorisi; zil simgesi ve (Sprint 9) anlık bildirim tercihi buna göre. */
public enum NotificationCategory {
    TRIP_STATUS,
    APPROACH,
    ATTENDANCE,
    OPERATIONS,
    REQUESTS,
    ANNOUNCEMENT,
    REMINDER,
    OTHER
}
