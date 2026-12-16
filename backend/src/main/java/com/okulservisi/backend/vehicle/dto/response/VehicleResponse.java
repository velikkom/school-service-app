package com.okulservisi.backend.vehicle.dto.response;

import com.okulservisi.backend.vehicle.entity.VehicleOwnershipType;

/** {@code ownershipType}: COMPANY | RENTED_WITH_DRIVER. {@code assignedDriverId}: sabit şoför ({@code null} = atanmamış). */
public record VehicleResponse(
        Long id,
        String plate,
        Integer capacity,
        String model,
        boolean isActive,
        VehicleOwnershipType ownershipType,
        Long assignedDriverId) {
}
