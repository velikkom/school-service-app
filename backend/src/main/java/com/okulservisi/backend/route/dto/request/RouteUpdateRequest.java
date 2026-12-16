package com.okulservisi.backend.route.dto.request;

import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.Pattern;
import com.okulservisi.backend.route.entity.RouteDirection;

/** Kısmi güncelleme (PATCH, ADMIN). */
/** Kısmi güncelleme (D-2): null alan değişmez. */
public record RouteUpdateRequest(
        @Size(max = 150, message = "Ad en fazla 150 karakter olabilir.")
        @Pattern(regexp = "(?s).*\\S.*", message = "Ad boş olamaz.") String name,
        RouteDirection direction,
        Boolean isActive,
        java.time.LocalTime targetTime) {
}
