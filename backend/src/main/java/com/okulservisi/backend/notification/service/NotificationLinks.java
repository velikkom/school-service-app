package com.okulservisi.backend.notification.service;

import com.okulservisi.backend.user.entity.Role;
import com.okulservisi.backend.user.entity.User;
import java.util.function.Function;

/**
 * §28 — bildirim {@code link} değerleri: frontend'in GERÇEK route'ları (frontend/src/app/(protected)/** ve
 * lib/rbac/access.js). Sefer olaylarında bağlantı alıcının rolüne göre seçilir: personel/yönetici sefer
 * detayına, veli/öğrenci "Servisim" ekranına gider.
 */
public final class NotificationLinks {

    public static final String MY_SERVICE = "/servisim";
    public static final String TRIPS = "/seferler";
    public static final String MY_REQUESTS = "/taleplerim";
    public static final String ATTENDANCE_CORRECTIONS = "/yoklama-duzeltmeleri";
    public static final String STOP_CHANGE_QUEUE = "/veli-talepleri";
    public static final String ENROLLMENT_QUEUE = "/ogrenci-kayit-talepleri";
    public static final String REGISTRATION_QUEUE = "/kayit-talepleri";
    public static final String NOTIFICATIONS = "/bildirimler";
    /** §32 ödeme hatırlatmaları (veli "Ödemeler" ekranı). */
    public static final String PAYMENTS = "/odemeler";

    private NotificationLinks() {
    }

    public static String trip(Long tripId) {
        return TRIPS + "/" + tripId;
    }

    /** Sefer olayı: ADMIN/DRIVER/HOSTESS → {@code /seferler/{id}}, PARENT/STUDENT → {@code /servisim}. */
    public static String tripFor(User user, Long tripId) {
        Role role = user.getRole();
        return role == Role.PARENT || role == Role.STUDENT ? MY_SERVICE : trip(tripId);
    }

    public static Function<User, String> tripFor(Long tripId) {
        return user -> tripFor(user, tripId);
    }

    /** Durak değişikliği sonucu: veli → {@code /taleplerim}, öğrenci → {@code /servisim}. */
    public static Function<User, String> familyRequest() {
        return user -> user.getRole() == Role.PARENT ? MY_REQUESTS : MY_SERVICE;
    }
}
