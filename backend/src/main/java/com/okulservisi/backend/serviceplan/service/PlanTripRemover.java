package com.okulservisi.backend.serviceplan.service;

import com.okulservisi.backend.trip.entity.Trip;
import com.okulservisi.backend.trip.entity.TripStatus;
import com.okulservisi.backend.trip.repository.TripRepository;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * docs/API.md §33 "Sefer kaldırma (plan/tatil kaynaklı)": bağlı kaydı olmayan {@code PLANNED} sefer silinir; bağlı
 * kaydı (veli bildirimi, operasyon kaydı, yoklama, yoklama düzeltme talebi, konum) olan sefer iptal edilir. §21'in
 * sefer başına iptal bildirimi bu yolla yazılmaz (çağıran özet bildirim yazar).
 */
@Component
@RequiredArgsConstructor
public class PlanTripRemover {

    private final TripRepository tripRepository;
    private final Clock clock;

    /**
     * Seferleri id sırasıyla kilitler ve kilit altında okunan güncel durumla {@code filter}'ı uygular (yalnız
     * {@code PLANNED} olanlar zaten aday).
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<Trip> lockPlanned(Collection<Long> tripIds, Predicate<Trip> filter) {
        if (tripIds.isEmpty()) {
            return List.of();
        }
        List<Trip> result = new ArrayList<>();
        for (Trip trip : tripRepository.findAllByIdForUpdate(tripIds)) {
            if (trip.getStatus() == TripStatus.PLANNED && filter.test(trip)) {
                result.add(trip);
            }
        }
        return result;
    }

    /** Kilitli {@code PLANNED} seferleri kaldırır; kaldırılan sefer sayısını döndürür. */
    @Transactional(propagation = Propagation.MANDATORY)
    public int remove(List<Trip> lockedTrips, String reason) {
        if (lockedTrips.isEmpty()) {
            return 0;
        }
        Set<Long> withDependents = new HashSet<>(
                tripRepository.findIdsWithDependents(lockedTrips.stream().map(Trip::getId).toList()));
        List<Trip> toDelete = new ArrayList<>();
        for (Trip trip : lockedTrips) {
            if (withDependents.contains(trip.getId())) {
                trip.setStatus(TripStatus.CANCELLED);
                trip.setCancelledAt(clock.instant());
                trip.setCancellationReason(reason);
            } else {
                toDelete.add(trip);
            }
        }
        tripRepository.deleteAll(toDelete);
        tripRepository.flush();
        return lockedTrips.size();
    }
}
