package com.okulservisi.backend.vehicle.dto.request;

import com.okulservisi.backend.vehicle.entity.VehicleOwnershipType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/**
 * docs/API.md "5. Araç": plaka normalize+unique, {@code capacity} zorunlu pozitif tam sayı,
 * {@code assignedDriverId} isteğe bağlı sabit şoför (aktif bir Driver olmalı). {@code ownershipType} verilmezse
 * COMPANY; RENTED_WITH_DRIVER için {@code assignedDriverId} zorunludur.
 */
public record VehicleCreateRequest(
        @NotBlank(message = "Plaka zorunludur.") String plate,
        @NotNull(message = "Kapasite zorunludur.") @Positive(message = "Kapasite pozitif olmalıdır.") Integer capacity,
        String model,
        Long assignedDriverId,
        VehicleOwnershipType ownershipType) {
}
