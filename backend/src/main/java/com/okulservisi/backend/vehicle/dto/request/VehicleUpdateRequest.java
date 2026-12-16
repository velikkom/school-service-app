package com.okulservisi.backend.vehicle.dto.request;

import com.okulservisi.backend.vehicle.entity.VehicleOwnershipType;
import jakarta.validation.constraints.Positive;

/** Kısmi güncelleme (PATCH, ADMIN). {@code isActive} de bu endpoint üzerinden (ADMIN) değiştirilir —
 * docs/API.md bu modül için ayrı bir deactivate alt-endpoint'i tanımlamamıştır.
 *
 * <p>Sabit şoför: {@code assignedDriverId} verilirse atanır/değiştirilir; {@code removeAssignedDriver=true}
 * atamayı kaldırır (TripUpdateRequest'teki hostessId/removeHostess deseniyle aynı). İkisi birlikte → 400.
 * {@code ownershipType} türü değiştirir; sonuçta kiralık araçta sabit şoför yoksa → 400.
 */
public record VehicleUpdateRequest(
        String plate,
        @Positive(message = "Kapasite pozitif olmalıdır.") Integer capacity,
        String model,
        Boolean isActive,
        Long assignedDriverId,
        Boolean removeAssignedDriver,
        VehicleOwnershipType ownershipType) {
}
