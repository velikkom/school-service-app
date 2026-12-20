package com.okulservisi.backend.push.entity;

import com.okulservisi.backend.notification.entity.NotificationCategory;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * V26 {@code notification_preference} — kullanıcının kategori bazlı anlık bildirim tercihi (docs/API.md §29).
 * Kayıt yoksa kategori açık sayılır. Yazımlar yerel upsert sorgusuyla yapılır.
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@IdClass(NotificationPreferenceId.class)
@Table(name = "notification_preference")
public class NotificationPreference {

    @Id
    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Id
    @Enumerated(EnumType.STRING)
    @Column(name = "category", nullable = false, length = 30)
    private NotificationCategory category;

    @Column(name = "push_enabled", nullable = false)
    private boolean pushEnabled;

    @Column(name = "updated_at", nullable = false, insertable = false, updatable = false)
    private Instant updatedAt;
}
