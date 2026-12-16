package com.okulservisi.backend.vehicle.entity;

/**
 * Araç türü (V19, 2026-12-13). {@code COMPANY}: şirket aracı — sabit şoför isteğe bağlı, bir şoföre birden çok
 * şirket aracı atanabilir. {@code RENTED_WITH_DRIVER}: şoförüyle kiralık — sabit şoför zorunlu ve o şoför başka
 * araca atanamaz; seferde
 * şoför otomatik gelir, gelemezse o sefer için yedek yazılabilir.
 */
public enum VehicleOwnershipType {
    COMPANY,
    RENTED_WITH_DRIVER
}
