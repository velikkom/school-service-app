package com.okulservisi.backend.route.dto.request;

import com.okulservisi.backend.route.entity.RouteDirection;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.LocalTime;

/**
 * docs/API.md "7. Güzergâh/Durak": {@code Route}: {@code name}, {@code direction} (MORNING = Toplama, AFTERNOON =
 * Dağıtım), {@code targetTime} (V22, isteğe bağlı: Toplamada okula varış, Dağıtımda okuldan çıkış),
 * {@code schoolId} (V23, isteğe bağlı: güzergâhın okulu; olmayan id 400).
 */
public record RouteCreateRequest(
        @NotBlank(message = "Ad zorunludur.") String name,
        @NotNull(message = "Yön zorunludur.") RouteDirection direction,
        LocalTime targetTime,
        Long schoolId) {

    /** Okulsuz kısa kurucu (V23 öncesi çağrılarla uyum). */
    public RouteCreateRequest(String name, RouteDirection direction, LocalTime targetTime) {
        this(name, direction, targetTime, null);
    }
}
