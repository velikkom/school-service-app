package com.okulservisi.backend.push.entity;

import com.okulservisi.backend.notification.entity.NotificationCategory;
import java.io.Serializable;
import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** {@link NotificationPreference} bileşik anahtarı (user_id, category). */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode
public class NotificationPreferenceId implements Serializable {

    private Long userId;
    private NotificationCategory category;
}
