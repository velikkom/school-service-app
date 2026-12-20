package com.okulservisi.backend.tracking.service.impl;

import com.okulservisi.backend.auth.security.AuthenticatedUser;
import com.okulservisi.backend.common.exception.BadRequestException;
import com.okulservisi.backend.common.exception.ConflictException;
import com.okulservisi.backend.common.exception.NotFoundException;
import com.okulservisi.backend.tracking.dto.request.LocationBatchRequest;
import com.okulservisi.backend.tracking.dto.request.LocationCreateRequest;
import com.okulservisi.backend.tracking.dto.response.LocationBatchResponse;
import com.okulservisi.backend.tracking.dto.response.LocationResponse;
import com.okulservisi.backend.tracking.entity.VehicleLocation;
import com.okulservisi.backend.tracking.policy.TrackingAccessGuard;
import com.okulservisi.backend.tracking.repository.VehicleLocationRepository;
import com.okulservisi.backend.tracking.service.TrackingService;
import com.okulservisi.backend.tracking.service.TripApproachNotifier;
import com.okulservisi.backend.trip.entity.Trip;
import com.okulservisi.backend.trip.entity.TripStatus;
import com.okulservisi.backend.trip.policy.TripAccessGuard;
import com.okulservisi.backend.trip.repository.TripRepository;
import com.okulservisi.backend.user.entity.Role;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** docs/API.md "16. Konum takibi" (bkz. docs/RBAC_MATRIX.md). */
@Slf4j
@Service
@RequiredArgsConstructor
public class TrackingServiceImpl implements TrackingService {

    /** docs/API.md "16. Konum takibi": {@code isOffline} örneği ">90s güncel değilse". */
    private static final long OFFLINE_THRESHOLD_SECONDS = 90;

    /** Sprint 5: {@code recordedAt} sunucu saatinden en fazla bu kadar ileride olabilir (saat kayması payı). */
    private static final Duration MAX_FUTURE_SKEW = Duration.ofMinutes(2);

    /** Sprint 5 (yalnız toplu uç): sefer başlangıcından bu kadar eski noktalar atlanır. */
    private static final Duration MAX_BEFORE_TRIP_START = Duration.ofMinutes(10);

    /** §28: toplu uçta yaklaşma kontrolü için en yeni noktanın en fazla yaşı. */
    private static final Duration APPROACH_MAX_POINT_AGE = Duration.ofMinutes(2);

    private static final String FUTURE_RECORDED_AT_MESSAGE = "recordedAt gelecekte olamaz.";

    private final TripRepository tripRepository;
    private final VehicleLocationRepository vehicleLocationRepository;
    private final TripAccessGuard tripAccessGuard;
    private final TrackingAccessGuard trackingAccessGuard;
    private final Clock clock;
    private final TripApproachNotifier approachNotifier;

    @Override
    @Transactional
    public VehicleLocation recordLocation(Long tripId, LocationCreateRequest request, AuthenticatedUser principal) {
        Trip trip = assertDriverTripInProgress(tripId, principal);
        Instant recordedAt = normalize(request.recordedAt());
        if (isTooFarInFuture(recordedAt, clock.instant())) {
            throw new BadRequestException(FUTURE_RECORDED_AT_MESSAGE);
        }

        // Idempotent: aynı sefer + aynı recordedAt tekrarında yeni satır yazılmaz, mevcut kayıt döner.
        VehicleLocation location = vehicleLocationRepository.findFirstByTripIdAndRecordedAt(trip.getId(), recordedAt)
                .orElseGet(() -> vehicleLocationRepository.save(
                        newLocation(trip, request.lat(), request.lng(), recordedAt)));
        checkApproachSafely(trip.getId(), request.lat(), request.lng());
        return location;
    }

    /** §28: yaklaşma bildirimi konum yazımını ASLA bozmaz (ayrı transaction + yakala/logla). */
    private void checkApproachSafely(Long tripId, Double lat, Double lng) {
        if (lat == null || lng == null) {
            return;
        }
        try {
            approachNotifier.checkApproach(tripId, lat, lng);
        } catch (RuntimeException ex) {
            log.warn("Yaklaşma bildirimi kontrolü başarısız (tripId={}): {}", tripId, ex.toString());
        }
    }

    @Override
    @Transactional
    public LocationBatchResponse recordLocations(Long tripId, LocationBatchRequest request,
            AuthenticatedUser principal) {
        Trip trip = assertDriverTripInProgress(tripId, principal);
        List<LocationCreateRequest> points = request.points();

        // Önce tümü doğrulanır: tek bir gelecekteki nokta tüm isteği reddeder (hiçbiri yazılmaz).
        Instant now = clock.instant();
        for (LocationCreateRequest point : points) {
            if (isTooFarInFuture(normalize(point.recordedAt()), now)) {
                throw new BadRequestException(FUTURE_RECORDED_AT_MESSAGE);
            }
        }

        Instant minAllowed = trip.getStartedAt() == null ? null : trip.getStartedAt().minus(MAX_BEFORE_TRIP_START);

        // Sefer başlangıcından çok eski olanları ele, batch içi yinelenen recordedAt'leri tekilleştir (ilk kazanır).
        Map<Instant, LocationCreateRequest> candidates = new LinkedHashMap<>();
        for (LocationCreateRequest point : points) {
            Instant recordedAt = normalize(point.recordedAt());
            if (minAllowed != null && recordedAt.isBefore(minAllowed)) {
                continue;
            }
            candidates.putIfAbsent(recordedAt, point);
        }

        // Bu sefer için zaten kayıtlı recordedAt'ler atlanır (istemci yeniden denemesi güvenli).
        Set<Instant> existing = candidates.isEmpty()
                ? Set.of()
                : new HashSet<>(vehicleLocationRepository.findRecordedAtByTripIdAndRecordedAtIn(
                        trip.getId(), candidates.keySet()));

        List<VehicleLocation> toSave = new ArrayList<>();
        candidates.forEach((recordedAt, point) -> {
            if (!existing.contains(recordedAt)) {
                toSave.add(newLocation(trip, point.lat(), point.lng(), recordedAt));
            }
        });
        vehicleLocationRepository.saveAll(toSave);

        // §28: toplu uçta yalnız en yeni nokta ve 2 dakikadan yeni ise yaklaşma değerlendirilir.
        candidates.entrySet().stream()
                .max(Map.Entry.comparingByKey())
                .filter(latest -> !latest.getKey().isBefore(now.minus(APPROACH_MAX_POINT_AGE)))
                .ifPresent(latest -> checkApproachSafely(trip.getId(), latest.getValue().lat(), latest.getValue().lng()));

        int accepted = toSave.size();
        return new LocationBatchResponse(accepted, points.size() - accepted);
    }

    private Trip assertDriverTripInProgress(Long tripId, AuthenticatedUser principal) {
        Trip trip = trackingAccessGuard.assertDriverAssignedTrip(tripId, principal);
        if (trip.getStatus() != TripStatus.IN_PROGRESS) {
            throw new ConflictException(
                    "Sefer IN_PROGRESS durumda değilken konum gönderilemez (mevcut durum: " + trip.getStatus() + ").");
        }
        return trip;
    }

    private static boolean isTooFarInFuture(Instant recordedAt, Instant now) {
        return recordedAt.isAfter(now.plus(MAX_FUTURE_SKEW));
    }

    /**
     * PostgreSQL {@code timestamptz} mikro saniye hassasiyetindedir; karşılaştırma/idempotency tutarlı olsun diye
     * {@code recordedAt} yazmadan ve aramadan önce mikro saniyeye kesilir.
     */
    private static Instant normalize(Instant recordedAt) {
        return recordedAt.truncatedTo(ChronoUnit.MICROS);
    }

    private static VehicleLocation newLocation(Trip trip, Double lat, Double lng, Instant recordedAt) {
        VehicleLocation location = new VehicleLocation();
        location.setTrip(trip);
        location.setLat(BigDecimal.valueOf(lat));
        location.setLng(BigDecimal.valueOf(lng));
        location.setRecordedAt(recordedAt);
        return location;
    }

    @Override
    @Transactional(readOnly = true)
    public LocationResponse getLatest(Long tripId, AuthenticatedUser principal) {
        Trip trip = tripRepository.findById(tripId).orElseThrow(() -> NotFoundException.of("Sefer", tripId));
        tripAccessGuard.assertReadableForTracking(tripId, principal);
        if (principal.getRole() != Role.ADMIN && trip.getStatus() != TripStatus.IN_PROGRESS) {
            throw NotFoundException.of("Sefer", tripId);
        }

        VehicleLocation location = vehicleLocationRepository.findFirstByTripIdOrderByRecordedAtDesc(tripId)
                .orElseThrow(() -> new NotFoundException("Bu sefer için henüz konum kaydı yok."));

        long staleSeconds = Math.max(0, Duration.between(location.getRecordedAt(), clock.instant()).getSeconds());
        boolean offline = staleSeconds > OFFLINE_THRESHOLD_SECONDS;
        return new LocationResponse(
                location.getLat().doubleValue(),
                location.getLng().doubleValue(),
                location.getRecordedAt(),
                staleSeconds,
                offline);
    }
}
