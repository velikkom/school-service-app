package com.okulservisi.backend.route.dto.request;

import com.okulservisi.backend.route.entity.RouteDirection;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalTime;

/** Kısmi güncelleme (PATCH, ADMIN; D-2): null alan değişmez. V23: {@code schoolId} okulu bağlar (olmayan id
 * 400); {@code clearSchool=true} bağı kaldırır ({@code schoolId} ile birlikte 400). */
public record RouteUpdateRequest(
        @Size(max = 150, message = "Ad en fazla 150 karakter olabilir.")
        @Pattern(regexp = "(?s).*\\S.*", message = "Ad boş olamaz.") String name,
        RouteDirection direction,
        Boolean isActive,
        LocalTime targetTime,
        Long schoolId,
        Boolean clearSchool) {

    /** Okul alanları olmadan kısa kurucu (V23 öncesi çağrılarla uyum). */
    public RouteUpdateRequest(String name, RouteDirection direction, Boolean isActive, LocalTime targetTime) {
        this(name, direction, isActive, targetTime, null, null);
    }
}
