package com.okulservisi.backend.route.dto.request;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalTime;

/** docs/API.md "7. Güzergâh/Durak": {@code Stop}: {@code name}, {@code sequenceNo} (route içinde
 * benzersiz), {@code plannedTime}. {@code routeId} path'ten gelir, body'de tekrar edilmez. V22: isteğe bağlı
 * {@code latitude}/{@code longitude} (ikisi birlikte) ve {@code note} (tarif notu). */
public record StopCreateRequest(
        @NotBlank(message = "Ad zorunludur.") String name,
        @NotNull(message = "sequenceNo zorunludur.") @Positive(message = "sequenceNo pozitif olmalıdır.") Integer sequenceNo,
        @NotNull(message = "plannedTime zorunludur.") LocalTime plannedTime,
        @DecimalMin(value = "-90", message = "Enlem -90 ile 90 arasında olmalıdır.")
        @DecimalMax(value = "90", message = "Enlem -90 ile 90 arasında olmalıdır.") BigDecimal latitude,
        @DecimalMin(value = "-180", message = "Boylam -180 ile 180 arasında olmalıdır.")
        @DecimalMax(value = "180", message = "Boylam -180 ile 180 arasında olmalıdır.") BigDecimal longitude,
        @Size(max = 300, message = "Tarif notu en fazla 300 karakter olabilir.") String note) {
}
