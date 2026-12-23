package com.okulservisi.backend.trip.service;

import com.okulservisi.backend.route.entity.Route;
import com.okulservisi.backend.route.entity.RouteDirection;
import com.okulservisi.backend.route.repository.StopRepository;
import com.okulservisi.backend.trip.entity.Trip;
import com.okulservisi.backend.trip.entity.TripStatus;
import java.time.Duration;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Sefer personel/araç çakışma kuralı (docs/API.md §9, V22 + Sprint 10 aralık kuralı). Eskiden
 * {@code TripServiceImpl} içindeydi; §33 servis planı üretimi ve plan–plan çakışma denetimi de aynı kuralı
 * kullansın diye ayrıldı. Güzergâh saatleri (durak saatleri + hedef saat) çağrı başına bir {@link RouteTimes}
 * önbelleğinde tutulur: toplu üretimde her güzergâh için durak sorgusu bir kez yapılır.
 */
@Component
@RequiredArgsConstructor
public class TripCrewRules {

    /** Sprint 10: güzergâh saatlerinden süre hesaplanamadığında (en az iki farklı saat yoksa) varsayılan sefer süresi. */
    private static final Duration DEFAULT_TRIP_DURATION = Duration.ofMinutes(60);
    /** Sprint 10: planlanan çıkış + süre gece yarısını aşarsa aralık burada kesilir. */
    private static final LocalTime LATEST_WINDOW_END = LocalTime.of(23, 59);

    private final StopRepository stopRepository;

    /** Seferin zaman aralığı (dahil). */
    public record Window(LocalTime start, LocalTime end) {
        public boolean overlaps(Window o) {
            return !start.isAfter(o.end) && !o.start.isAfter(end);
        }

        public String label() {
            return TripLabels.time(start) + "–" + TripLabels.time(end);
        }
    }

    /** Güzergâh id → durak saatleri + hedef saat önbelleği (tek işlem/çağrı ömürlü). */
    public final class RouteTimes {
        private final Map<Long, List<LocalTime>> times = new HashMap<>();

        List<LocalTime> of(Route route) {
            return times.computeIfAbsent(route.getId(), id -> {
                List<LocalTime> list = new ArrayList<>();
                stopRepository.findByRouteIdOrderBySequenceNoAsc(id).forEach(st -> {
                    if (st.getPlannedTime() != null) {
                        list.add(st.getPlannedTime());
                    }
                });
                if (route.getTargetTime() != null) {
                    list.add(route.getTargetTime());
                }
                return list;
            });
        }
    }

    public RouteTimes newCache() {
        return new RouteTimes();
    }

    /**
     * Sprint 10 (docs/API.md §9, 2026-12-21): {@code plannedStart} varsa aralık {@code [plannedStart, plannedStart +
     * süre]}; süre = güzergâhın durak saatleri ve hedef saatinin en geçi − en erkeni (en az iki farklı saat yoksa
     * 60 dk; gece yarısını aşarsa 23:59'da kesilir). {@code plannedStart} yoksa güzergâh saatlerinin en erkeni–en
     * geçi; o da yoksa {@code null} (aynı yön kuralı).
     */
    public Window windowOf(Route route, LocalTime plannedStart, RouteTimes cache) {
        List<LocalTime> times = cache.of(route);
        LocalTime routeMin = times.stream().min(LocalTime::compareTo).orElse(null);
        LocalTime routeMax = times.stream().max(LocalTime::compareTo).orElse(null);
        if (plannedStart == null) {
            return routeMin == null ? null : new Window(routeMin, routeMax);
        }
        Duration duration = routeMin != null && routeMax.isAfter(routeMin)
                ? Duration.between(routeMin, routeMax)
                : DEFAULT_TRIP_DURATION;
        long endSecond = plannedStart.toSecondOfDay() + duration.getSeconds();
        LocalTime end = endSecond >= LATEST_WINDOW_END.toSecondOfDay()
                ? LATEST_WINDOW_END
                : LocalTime.ofSecondOfDay(endSecond);
        if (end.isBefore(plannedStart)) {
            end = plannedStart;
        }
        return new Window(plannedStart, end);
    }

    /** İki zaman aralığı çakışıyor mu (aralığı hesaplanamayan tarafta aynı yön = çakışma). */
    public boolean clashes(Window mine, RouteDirection myDirection, Window theirs, RouteDirection theirDirection) {
        return mine == null || theirs == null ? myDirection == theirDirection : mine.overlaps(theirs);
    }

    /**
     * Aynı günün seferleri ({@code sameDayTrips}; iptal edilenler yok sayılır) arasında araç/şoför/hostes çakışması.
     *
     * @return çakışma mesajı (409 metni) veya {@code null}.
     */
    public String findConflict(Long excludingTripId, RouteDirection direction, Route route, LocalTime plannedStart,
            Long vehicleId, Long driverId, Long hostessId, Collection<Trip> sameDayTrips, RouteTimes cache) {
        Window mine = null;
        boolean mineComputed = false;
        for (Trip other : sameDayTrips) {
            if (other.getStatus() == TripStatus.CANCELLED
                    || (excludingTripId != null && excludingTripId.equals(other.getId()))) {
                continue;
            }
            boolean sameVehicle = other.getVehicle().getId().equals(vehicleId);
            boolean sameDriver = other.getDriver().getId().equals(driverId);
            boolean sameHostess = hostessId != null && other.getHostess() != null
                    && other.getHostess().getId().equals(hostessId);
            if (!sameVehicle && !sameDriver && !sameHostess) {
                continue;
            }
            if (!mineComputed) {
                mine = windowOf(route, plannedStart, cache);
                mineComputed = true;
            }
            Window theirs = windowOf(other.getRoute(), other.getPlannedStartTime(), cache);
            if (!clashes(mine, direction, theirs, other.getDirection())) {
                continue;
            }
            String when = theirs == null ? "aynı yönde" : "saatleri çakışan (" + theirs.label() + ")";
            String who = sameVehicle ? "Bu araç" : sameDriver ? "Bu şoför" : "Bu hostes";
            return who + ", bu tarihte " + when + " başka bir sefere atanmış.";
        }
        return null;
    }
}
