package com.okulservisi.backend.driver.dto.request;

import jakarta.validation.constraints.NotNull;
import java.util.List;

/**
 * {@code PUT /api/drivers/{id}/vehicles} (ADMIN): şoförün sabit araç listesini TAMAMEN değiştirir.
 * Boş liste = şoförün tüm araç atamaları kaldırılır. Listede olup başka şoföre atanmış araç bu şoföre
 * devredilir (her aracın en fazla bir sabit şoförü vardır).
 */
public record DriverVehiclesRequest(@NotNull(message = "Araç listesi zorunludur.") List<Long> vehicleIds) {
}
