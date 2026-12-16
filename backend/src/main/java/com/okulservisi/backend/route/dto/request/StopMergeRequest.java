package com.okulservisi.backend.route.dto.request;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.List;

/**
 * {@code POST /api/routes/{routeId}/stops/merge} (ADMIN, V22): aynı apartman/siteden binen öğrencilerin duraklarını
 * tek ortak (MANUAL) durakta birleştirir. İlk durak hedef olur ve sırası/saatini korur; konum verilmezse hedefin
 * (yoksa ilk konumlu durağın) konumu kullanılır.
 */
public record StopMergeRequest(
        @NotNull(message = "Durak listesi zorunludur.") @Size(min = 2, message = "En az iki durak seçin.") List<Long> stopIds,
        @NotBlank(message = "Durak adı zorunludur.") @Size(max = 150, message = "Ad en fazla 150 karakter olabilir.") String name,
        @Size(max = 300, message = "Tarif notu en fazla 300 karakter olabilir.") String note,
        @DecimalMin(value = "-90", message = "Enlem -90 ile 90 arasında olmalıdır.")
        @DecimalMax(value = "90", message = "Enlem -90 ile 90 arasında olmalıdır.") BigDecimal latitude,
        @DecimalMin(value = "-180", message = "Boylam -180 ile 180 arasında olmalıdır.")
        @DecimalMax(value = "180", message = "Boylam -180 ile 180 arasında olmalıdır.") BigDecimal longitude) {
}
