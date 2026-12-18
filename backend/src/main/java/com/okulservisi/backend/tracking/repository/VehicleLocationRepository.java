package com.okulservisi.backend.tracking.repository;
import com.okulservisi.backend.tracking.entity.VehicleLocation;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface VehicleLocationRepository extends JpaRepository<VehicleLocation, Long> {

    Optional<VehicleLocation> findFirstByTripIdOrderByRecordedAtDesc(Long tripId);

    /** Tekil uç idempotency: aynı sefer + aynı {@code recordedAt} zaten kayıtlıysa onu döner. */
    Optional<VehicleLocation> findFirstByTripIdAndRecordedAt(Long tripId, Instant recordedAt);

    /** Toplu uç: verilen {@code recordedAt} değerlerinden bu sefer için zaten kayıtlı olanlar. */
    @Query("select v.recordedAt from VehicleLocation v where v.trip.id = :tripId and v.recordedAt in :recordedAts")
    List<Instant> findRecordedAtByTripIdAndRecordedAtIn(@Param("tripId") Long tripId,
            @Param("recordedAts") Collection<Instant> recordedAts);

    /** docs/DATABASE_DESIGN.md "vehicle_location ... Saklama: 90 gün" — silinen kayıt sayısını döner. */
    long deleteByRecordedAtBefore(Instant cutoff);
}
