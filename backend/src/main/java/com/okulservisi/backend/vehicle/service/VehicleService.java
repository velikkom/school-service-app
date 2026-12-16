package com.okulservisi.backend.vehicle.service;

import com.okulservisi.backend.vehicle.dto.request.VehicleCreateRequest;
import com.okulservisi.backend.vehicle.dto.request.VehicleUpdateRequest;
import com.okulservisi.backend.vehicle.entity.Vehicle;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/** docs/API.md "5. Araç" — ADMIN CRUD, plaka normalize (büyük harf, boşluksuz) + unique. */
public interface VehicleService {

    Page<Vehicle> list(String q, Boolean isActive, Pageable pageable);

    Vehicle getById(Long id);

    /**
     * {@code GET /api/vehicles/mine} (SADECE DRIVER, docs/RBAC_MATRIX.md "kendi atanmış aracı, salt
     * okunur").
     *
     * @throws com.okulservisi.backend.common.exception.NotFoundException principal için {@code
     *     Driver} profili yoksa, veya profil var ama ne iptal edilmemiş bir seferi ne de aktif bir
     *     sabit aracı varsa. Öncelik: en son iptal edilmemiş seferin aracı; yoksa aktif sabit araç.
     */
    Vehicle getActiveVehicleForDriver(Long userId);

    Vehicle create(VehicleCreateRequest request);

    Vehicle update(Long id, VehicleUpdateRequest request);

    /** Şoförün sabit araçları. @throws NotFoundException şoför yoksa. */
    List<Vehicle> listAssignedToDriver(Long driverId);

    /**
     * {@code PUT /api/drivers/{id}/vehicles}: şoförün sabit araç kümesini {@code vehicleIds} ile değiştirir
     * (listede olmayan önceki araçların ataması kaldırılır, listede olup başkasına atanmış olanlar devredilir).
     */
    List<Vehicle> replaceDriverVehicles(Long driverId, List<Long> vehicleIds);
}
