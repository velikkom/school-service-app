package com.okulservisi.backend.push.repository;

import com.okulservisi.backend.push.entity.PushSubscription;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface PushSubscriptionRepository extends JpaRepository<PushSubscription, Long> {

    Optional<PushSubscription> findByEndpoint(String endpoint);

    List<PushSubscription> findByUserIdIn(Collection<Long> userIds);

    /**
     * §29 abonelik kaydı — atomik upsert. {@code endpoint} başka kullanıcıya kayıtlıysa mevcut kullanıcıya
     * taşınır; anahtarlar yenilenir, hata sayacı sıfırlanır ve {@code created_at} yenilenir (kullanıcı başına
     * 10 sınırında "en eski" = en uzun süredir yeniden kaydedilmemiş abonelik).
     *
     * @return {@code [true]} = yeni satır, {@code [false]} = güncellendi, boş = endpoint başka kullanıcıda ve
     *     anahtarlar eşleşmiyor (taşınmaz).
     */
    @Transactional
    @Query(value = "INSERT INTO push_subscription (user_id, endpoint, p256dh, auth, user_agent) "
            + "VALUES (:userId, :endpoint, :p256dh, :auth, :userAgent) "
            + "ON CONFLICT (endpoint) DO UPDATE SET user_id = EXCLUDED.user_id, p256dh = EXCLUDED.p256dh, "
            + "auth = EXCLUDED.auth, user_agent = EXCLUDED.user_agent, failure_count = 0, created_at = now() "
            // Başka kullanıcıya ait endpoint yalnız aynı anahtarlarla (aynı tarayıcı aboneliği) taşınabilir.
            + "WHERE push_subscription.user_id = EXCLUDED.user_id "
            + "OR (push_subscription.p256dh = EXCLUDED.p256dh AND push_subscription.auth = EXCLUDED.auth) "
            + "RETURNING (xmax = 0)", nativeQuery = true)
    java.util.List<Boolean> upsert(@Param("userId") Long userId, @Param("endpoint") String endpoint, @Param("p256dh") String p256dh,
            @Param("auth") String auth, @Param("userAgent") String userAgent);

    /** Kullanıcı başına en yeni {@code keep} abonelik kalır, eskiler silinir. */
    @Transactional
    @Modifying
    @Query(value = "DELETE FROM push_subscription WHERE user_id = :userId AND id NOT IN ("
            + "SELECT id FROM push_subscription WHERE user_id = :userId ORDER BY created_at DESC, id DESC LIMIT :keep)",
            nativeQuery = true)
    int trimToNewest(@Param("userId") Long userId, @Param("keep") int keep);

    @Transactional
    @Modifying
    @Query("delete from PushSubscription s where s.userId = :userId and s.endpoint = :endpoint")
    int deleteByUserIdAndEndpoint(@Param("userId") Long userId, @Param("endpoint") String endpoint);

    @Transactional
    @Modifying
    @Query("delete from PushSubscription s where s.id = :id")
    int deleteByIdIfExists(@Param("id") Long id);

    @Transactional
    @Modifying
    @Query("update PushSubscription s set s.lastSuccessAt = :at, s.failureCount = 0 where s.id = :id")
    int markSuccess(@Param("id") Long id, @Param("at") Instant at);

    @Transactional
    @Modifying
    @Query("update PushSubscription s set s.failureCount = s.failureCount + 1 where s.id = :id")
    int incrementFailure(@Param("id") Long id);
}
