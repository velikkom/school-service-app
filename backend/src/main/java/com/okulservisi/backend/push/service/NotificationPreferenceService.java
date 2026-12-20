package com.okulservisi.backend.push.service;

import com.okulservisi.backend.common.exception.BadRequestException;
import com.okulservisi.backend.notification.entity.NotificationCategory;
import com.okulservisi.backend.push.dto.request.NotificationPreferenceUpdateRequest;
import com.okulservisi.backend.push.dto.response.NotificationPreferenceResponse;
import com.okulservisi.backend.push.entity.NotificationPreference;
import com.okulservisi.backend.push.repository.NotificationPreferenceRepository;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * docs/API.md §29 — kategori bazlı anlık bildirim tercihleri. Liste §28 kategorilerinin hepsidir
 * ({@code OTHER} hariç, enum sırasıyla); kayıt yoksa {@code pushEnabled: true}. {@code OPERATIONS} kilitlidir
 * (her zaman açık; kapatma isteği {@code 400}).
 */
@Service
@RequiredArgsConstructor
public class NotificationPreferenceService {

    public static final NotificationCategory LOCKED_CATEGORY = NotificationCategory.OPERATIONS;

    private final NotificationPreferenceRepository repository;

    @Transactional(readOnly = true)
    public List<NotificationPreferenceResponse> list(Long userId) {
        Map<NotificationCategory, Boolean> stored = new EnumMap<>(NotificationCategory.class);
        for (NotificationPreference p : repository.findByUserId(userId)) {
            stored.put(p.getCategory(), p.isPushEnabled());
        }
        List<NotificationPreferenceResponse> result = new ArrayList<>();
        for (NotificationCategory category : configurableCategories()) {
            boolean locked = category == LOCKED_CATEGORY;
            boolean enabled = locked || stored.getOrDefault(category, Boolean.TRUE);
            result.add(new NotificationPreferenceResponse(category, enabled, locked));
        }
        return result;
    }

    @Transactional
    public List<NotificationPreferenceResponse> update(Long userId, NotificationPreferenceUpdateRequest request) {
        Map<NotificationCategory, Boolean> changes = new LinkedHashMap<>();
        for (NotificationPreferenceUpdateRequest.Item item : request.items()) {
            NotificationCategory category = parse(item.category());
            if (category == LOCKED_CATEGORY && !item.pushEnabled()) {
                throw new BadRequestException("OPERATIONS bildirimleri kapatılamaz.");
            }
            changes.put(category, item.pushEnabled());
        }
        changes.forEach((category, enabled) -> {
            if (category != LOCKED_CATEGORY) {
                repository.upsert(userId, category.name(), enabled);
            }
        });
        return list(userId);
    }

    private static NotificationCategory parse(String raw) {
        NotificationCategory category;
        try {
            category = NotificationCategory.valueOf(raw.trim());
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException("Bilinmeyen bildirim kategorisi.");
        }
        if (category == NotificationCategory.OTHER) {
            throw new BadRequestException("Bilinmeyen bildirim kategorisi.");
        }
        return category;
    }

    private static List<NotificationCategory> configurableCategories() {
        List<NotificationCategory> list = new ArrayList<>();
        for (NotificationCategory c : NotificationCategory.values()) {
            if (c != NotificationCategory.OTHER) {
                list.add(c);
            }
        }
        return list;
    }
}
