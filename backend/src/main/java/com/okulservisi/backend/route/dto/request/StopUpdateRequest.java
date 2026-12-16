package com.okulservisi.backend.route.dto.request;

import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import java.time.LocalTime;

public record StopUpdateRequest(
        @Size(max = 150, message = "Ad en fazla 150 karakter olabilir.")
        @Pattern(regexp = "(?s).*\\S.*", message = "Ad boş olamaz.") String name,
        @Positive(message = "sequenceNo pozitif olmalıdır.") Integer sequenceNo,
        LocalTime plannedTime,
        @jakarta.validation.constraints.DecimalMin(value = "-90", message = "Enlem -90 ile 90 arasında olmalıdır.")
        @jakarta.validation.constraints.DecimalMax(value = "90", message = "Enlem -90 ile 90 arasında olmalıdır.")
        java.math.BigDecimal latitude,
        @jakarta.validation.constraints.DecimalMin(value = "-180", message = "Boylam -180 ile 180 arasında olmalıdır.")
        @jakarta.validation.constraints.DecimalMax(value = "180", message = "Boylam -180 ile 180 arasında olmalıdır.")
        java.math.BigDecimal longitude,
        /** V22: verilirse yazılır; boş metin notu siler. */
        @Size(max = 300, message = "Tarif notu en fazla 300 karakter olabilir.") String note,
        /** V22: {@code true} = konumu kaldır (latitude/longitude ile birlikte gönderilemez). */
        Boolean clearLocation) {
}
