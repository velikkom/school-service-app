package com.okulservisi.backend.push.dto.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * docs/API.md §29 {@code PUT /api/notification-preferences} — {@code { items: [{ category, pushEnabled }] }}.
 * Kategori metin olarak alınır; bilinmeyen değer ({@code OTHER} dahil) servis katmanında {@code 400} olur.
 */
public record NotificationPreferenceUpdateRequest(
        @NotNull(message = "items zorunludur.")
        @Size(max = 20, message = "items en fazla 20 öğe içerebilir.")
        List<@NotNull @Valid Item> items) {

    public record Item(
            @NotBlank(message = "category zorunludur.") String category,
            @NotNull(message = "pushEnabled zorunludur.") Boolean pushEnabled) {
    }
}
