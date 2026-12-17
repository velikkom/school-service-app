package com.okulservisi.backend.school.dto.request;

import com.okulservisi.backend.common.validation.ValidTrPhone;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import java.math.BigDecimal;

/** docs/API.md §20: {@code name} zorunlu ve benzersizdir (büyük/küçük harf duyarsız). V23: isteğe bağlı
 * {@code latitude}/{@code longitude} (ikisi birlikte). */
public record SchoolCreateRequest(
        @NotBlank(message = "Okul adı zorunludur.") String name,
        String address,
        @ValidTrPhone String phone,
        @DecimalMin(value = "-90", message = "Enlem -90 ile 90 arasında olmalıdır.")
        @DecimalMax(value = "90", message = "Enlem -90 ile 90 arasında olmalıdır.") BigDecimal latitude,
        @DecimalMin(value = "-180", message = "Boylam -180 ile 180 arasında olmalıdır.")
        @DecimalMax(value = "180", message = "Boylam -180 ile 180 arasında olmalıdır.") BigDecimal longitude) {

    /** Konumsuz kısa kurucu (V23 öncesi çağrılarla uyum). */
    public SchoolCreateRequest(String name, String address, String phone) {
        this(name, address, phone, null, null);
    }
}
