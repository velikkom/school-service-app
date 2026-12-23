package com.okulservisi.backend.notification.repository;
import com.okulservisi.backend.notification.entity.Notification;

import com.okulservisi.backend.notification.entity.NotificationCategory;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

public interface NotificationRepository extends JpaRepository<Notification, Long> {

    Page<Notification> findByRecipientId(Long recipientId, Pageable pageable);

    /**
     * EKLENDİ (Faz H): {@code POST /api/notifications/{id}/read} nesne bazlı erişim kontrolü — bir
     * kullanıcı SADECE kendi {@code recipient_user_id} ile eşleşen bildirimi bulabilir (başkasının
     * bildirimi bu sorguyla boş döner, çağıran taraf bunu 404'e çevirir — bkz. StudentAccessGuard ile
     * aynı "var/yok bilgisi sızdırılmaz" konvansiyonu).
     */
    Optional<Notification> findByIdAndRecipientId(Long id, Long recipientId);

    /**
     * 2026-11-18 — operasyon bildirimi: aynı (alıcı, kanal, event_key) zaten varsa HİÇBİR şey yazmaz
     * ({@code uq_notification_recipient_channel_event} kısmi benzersiz indeksi + {@code ON CONFLICT DO
     * NOTHING}). Eşzamanlı/tekrar işlenen olaylarda da tek kayıt kalır.
     *
     * @return eklenen satır sayısı (0 = zaten vardı).
     */
    @Modifying
    @Query(value = "INSERT INTO notification (recipient_user_id, channel, title, body, is_read, event_key, category, link) "
            + "VALUES (:recipientId, 'IN_APP', :title, :body, FALSE, :eventKey, :category, :link) ON CONFLICT DO NOTHING",
            nativeQuery = true)
    int insertInAppIfAbsent(@Param("recipientId") Long recipientId, @Param("title") String title,
            @Param("body") String body, @Param("eventKey") String eventKey, @Param("category") String category,
            @Param("link") String link);

    /**
     * 2026-12-20 (§29): {@link #insertInAppIfAbsent(Long, String, String, String, String, String)} ile aynı, ancak
     * gerçekten eklenen satırın id'sini döndürür (tekrar engellendiyse boş liste) — commit sonrası Web Push
     * yalnız YENİ bildirimler için tetiklensin diye. Çağıranın yazma işlemine katılır.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    @Query(value = "INSERT INTO notification (recipient_user_id, channel, title, body, is_read, event_key, category, link) "
            + "VALUES (:recipientId, 'IN_APP', :title, :body, FALSE, :eventKey, :category, :link) "
            + "ON CONFLICT DO NOTHING RETURNING id",
            nativeQuery = true)
    List<Long> insertInAppIfAbsentReturningId(@Param("recipientId") Long recipientId, @Param("title") String title,
            @Param("body") String body, @Param("eventKey") String eventKey, @Param("category") String category,
            @Param("link") String link);

    /** §29 push yükü için okunan alanlar. */
    interface PushNotificationView {
        Long getId();

        Long getRecipientId();

        NotificationCategory getCategory();

        String getTitle();

        String getBody();

        String getLink();
    }

    /** §29: verilen id'lerden yalnız IN_APP olanlar (push yükü), id sırasıyla. */
    @Query("select n.id as id, n.recipient.id as recipientId, n.category as category, n.title as title, "
            + "n.body as body, n.link as link from Notification n where n.id in :ids "
            + "and n.channel = com.okulservisi.backend.notification.entity.NotificationChannel.IN_APP order by n.id")
    List<PushNotificationView> findInAppForPush(@Param("ids") Collection<Long> ids);

    /** Eski imza (V25 öncesi): kategori {@code OTHER}, bağlantı yok. */
    default int insertInAppIfAbsent(Long recipientId, String title, String body, String eventKey) {
        return insertInAppIfAbsent(recipientId, title, body, eventKey, "OTHER", null);
    }

    /** §28 {@code GET /api/notifications/unread-count}: yalnız uygulama içi (IN_APP) okunmamışlar. */
    @Query("select count(n) from Notification n where n.recipient.id = :recipientId "
            + "and n.channel = com.okulservisi.backend.notification.entity.NotificationChannel.IN_APP and n.read = false")
    long countUnreadInApp(@Param("recipientId") Long recipientId);

    /** §28 {@code POST /api/notifications/read-all}: yalnız kendi okunmamışları; idempotent. */
    @Modifying
    @Query("update Notification n set n.read = true where n.recipient.id = :recipientId and n.read = false")
    int markAllRead(@Param("recipientId") Long recipientId);

    boolean existsByRecipientIdAndEventKey(Long recipientId, String eventKey);

    /** Toplu tekrar kontrolü için (alıcı, olay anahtarı) çifti. */
    interface RecipientEventKey {
        Long getRecipientId();

        String getEventKey();
    }

    /**
     * Sprint 13 B4: verilen olay anahtarlarından herhangi birine sahip bildirimlerin (alıcı, anahtar) çiftleri, tek
     * sorguda — {@link #existsByRecipientIdAndEventKey} ile aynı kural (kanal fark etmez), alıcı başına döngü yerine.
     */
    @Query("select distinct n.recipient.id as recipientId, n.eventKey as eventKey from Notification n "
            + "where n.eventKey in :eventKeys")
    List<RecipientEventKey> findRecipientEventKeys(@Param("eventKeys") Collection<String> eventKeys);

    long countByRecipientIdAndEventKey(Long recipientId, String eventKey);
}
