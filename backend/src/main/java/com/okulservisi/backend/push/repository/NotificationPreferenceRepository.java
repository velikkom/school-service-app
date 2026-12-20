package com.okulservisi.backend.push.repository;

import com.okulservisi.backend.push.entity.NotificationPreference;
import com.okulservisi.backend.push.entity.NotificationPreferenceId;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface NotificationPreferenceRepository extends JpaRepository<NotificationPreference, NotificationPreferenceId> {

    List<NotificationPreference> findByUserId(Long userId);

    /** Gönderimde toplu okuma: verilen alıcılardan push'u KAPALI olan (kullanıcı, kategori) kayıtları. */
    List<NotificationPreference> findByUserIdInAndPushEnabledFalse(Collection<Long> userIds);

    @Modifying
    @Query(value = "INSERT INTO notification_preference (user_id, category, push_enabled, updated_at) "
            + "VALUES (:userId, :category, :pushEnabled, now()) "
            + "ON CONFLICT (user_id, category) DO UPDATE SET push_enabled = EXCLUDED.push_enabled, updated_at = now()",
            nativeQuery = true)
    int upsert(@Param("userId") Long userId, @Param("category") String category,
            @Param("pushEnabled") boolean pushEnabled);
}
