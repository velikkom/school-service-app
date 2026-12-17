package com.okulservisi.backend.school.dto.request;

import com.okulservisi.backend.common.validation.ValidTrPhone;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import java.math.BigDecimal;

/** Kısmi güncelleme (PATCH, ADMIN). {@code isActive} de bu endpoint üzerinden (ADMIN) değiştirilir —
 * docs/API.md bu modül için ayrı bir deactivate alt-endpoint'i tanımlamamıştır (Vehicle ile aynı).
 * V23: {@code latitude}/{@code longitude} (ikisi birlikte); {@code clearLocation=true} konumu siler
 * (koordinatla birlikte gönderilemez). */
public record SchoolUpdateRequest(
        String name,
        String address,
        @ValidTrPhone String phone,
        Boolean isActive,
        @DecimalMin(value = "-90", message = "Enlem -90 ile 90 arasında olmalıdır.")
        @DecimalMax(value = "90", message = "Enlem -90 ile 90 arasında olmalıdır.") BigDecimal latitude,
        @DecimalMin(value = "-180", message = "Boylam -180 ile 180 arasında olmalıdır.")
        @DecimalMax(value = "180", message = "Boylam -180 ile 180 arasında olmalıdır.") BigDecimal longitude,
        Boolean clearLocation) {

    /** Konum alanları olmadan kısa kurucu (V23 öncesi çağrılarla uyum). */
    public SchoolUpdateRequest(String name, String address, String phone, Boolean isActive) {
        this(name, address, phone, isActive, null, null, null);
    }
}
