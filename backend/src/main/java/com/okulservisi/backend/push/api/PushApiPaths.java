package com.okulservisi.backend.push.api;

/** docs/API.md §29 — {@code PushController} / {@code NotificationPreferenceController} mapping sabitleri. */
public final class PushApiPaths {

    private PushApiPaths() {
    }

    public static final String PUSH_BASE = "/api/push";
    public static final String CONFIG = "/config";
    public static final String SUBSCRIPTIONS = "/subscriptions";

    public static final String PREFERENCES_BASE = "/api/notification-preferences";
}
