package com.okulservisi.backend.notification.service;

import com.okulservisi.backend.notification.entity.NotificationCategory;
import com.okulservisi.backend.notification.repository.NotificationRepository;
import com.okulservisi.backend.user.entity.User;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Function;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 2026-11-18 — operasyon olaylarının (sefer gecikmesi/saat değişikliği/iptal, personel ataması,
 * talep sonuçları) mevcut {@code notification} tablosu üzerinden IN_APP bildirimi.
 *
 * <p><b>Ne zaman oluşur:</b> çağıran domain servisinin transaction'ına KATILIR ({@link
 * Propagation#MANDATORY}) — iş kaydı commit edilmezse bildirim de oluşmaz (rollback ile birlikte
 * geri alınır), yani bildirim yalnızca işlem başarıyla kaydedildiğinde görünür.
 *
 * <p><b>Tekrar işlenme:</b> her olay deterministik bir {@code eventKey} taşır; aynı alıcıya aynı
 * anahtar ikinci kez yazılmaz ({@code ON CONFLICT DO NOTHING} + kısmi benzersiz indeks).
 */
@Service
@RequiredArgsConstructor
public class OperationalNotificationService {

    private static final int MAX_TITLE = 200;
    private static final int MAX_LINK = 300;

    private final NotificationRepository notificationRepository;

    /** Eski imza: kategori {@code OTHER}, bağlantı yok. */
    @Transactional(propagation = Propagation.MANDATORY)
    public int notify(Collection<User> recipients, String title, String body, String eventKey) {
        return notify(recipients, NotificationCategory.OTHER, title, body, eventKey, (String) null);
    }

    /** §28: tüm alıcılara aynı kategori + bağlantı. */
    @Transactional(propagation = Propagation.MANDATORY)
    public int notify(Collection<User> recipients, NotificationCategory category, String title, String body,
            String eventKey, String link) {
        return notify(recipients, category, title, body, eventKey, user -> link);
    }

    /**
     * §28: bağlantı alıcıya göre değişebilir (örn. veli → {@code /servisim}, personel → {@code /seferler/{id}};
     * bkz. {@link NotificationLinks}).
     *
     * @return gerçekten yeni yazılan bildirim sayısı.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public int notify(Collection<User> recipients, NotificationCategory category, String title, String body,
            String eventKey, Function<User, String> linkFor) {
        Map<Long, User> unique = new LinkedHashMap<>();
        for (User user : recipients) {
            if (user != null && user.isActive()) {
                unique.putIfAbsent(user.getId(), user);
            }
        }
        String safeTitle = title.length() > MAX_TITLE ? title.substring(0, MAX_TITLE) : title;
        String categoryName = (category == null ? NotificationCategory.OTHER : category).name();
        int inserted = 0;
        for (User user : unique.values()) {
            String link = linkFor == null ? null : linkFor.apply(user);
            if (link != null && link.length() > MAX_LINK) {
                link = null;
            }
            inserted += notificationRepository.insertInAppIfAbsent(user.getId(), safeTitle, body, eventKey,
                    categoryName, link);
        }
        return inserted;
    }
}
