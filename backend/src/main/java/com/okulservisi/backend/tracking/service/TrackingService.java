package com.okulservisi.backend.tracking.service;

import com.okulservisi.backend.auth.security.AuthenticatedUser;
import com.okulservisi.backend.tracking.dto.request.LocationBatchRequest;
import com.okulservisi.backend.tracking.dto.request.LocationCreateRequest;
import com.okulservisi.backend.tracking.dto.response.LocationBatchResponse;
import com.okulservisi.backend.tracking.dto.response.LocationResponse;
import com.okulservisi.backend.tracking.entity.VehicleLocation;

/** docs/API.md "16. Konum takibi" (bkz. docs/RBAC_MATRIX.md). */
public interface TrackingService {

    /**
     * {@code POST /api/tracking/trips/{tripId}/locations} — SADECE o sefere atanmış DRIVER, sefer
     * {@code IN_PROGRESS}. {@code recordedAt} sunucu saatinden 2 dk'dan fazla ileride ise 400. Aynı sefer +
     * aynı {@code recordedAt} zaten varsa yeni satır yazılmaz, mevcut kayıt döner (idempotent).
     */
    VehicleLocation recordLocation(Long tripId, LocationCreateRequest request, AuthenticatedUser principal);

    /**
     * {@code POST /api/tracking/trips/{tripId}/locations/batch} (Sprint 5) — tekil uçla aynı yetki/durum
     * kuralları; tek işlemde kaydedilir. Gelecekteki (2 dk+) herhangi bir nokta tüm isteği 400 ile reddeder.
     * Sefer başlangıcından 10 dk'dan eski ya da (sefer, {@code recordedAt}) olarak zaten kayıtlı/yinelenen
     * noktalar atlanır.
     */
    LocationBatchResponse recordLocations(Long tripId, LocationBatchRequest request, AuthenticatedUser principal);

    /**
     * {@code GET /api/tracking/trips/{tripId}/latest} — ADMIN tümü (sefer durumu fark etmez);
     * DRIVER/HOSTESS/PARENT/STUDENT SADECE kendi/ilişkili VE {@code IN_PROGRESS} durumundaki sefer.
     */
    LocationResponse getLatest(Long tripId, AuthenticatedUser principal);
}
