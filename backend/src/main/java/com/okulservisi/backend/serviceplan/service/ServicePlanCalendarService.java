package com.okulservisi.backend.serviceplan.service;

import com.okulservisi.backend.route.entity.Route;
import com.okulservisi.backend.route.entity.RouteDirection;
import com.okulservisi.backend.route.repository.RouteRepository;
import com.okulservisi.backend.serviceplan.dto.response.ServicePlanCalendarResponse;
import com.okulservisi.backend.serviceplan.dto.response.ServicePlanCalendarResponse.Cell;
import com.okulservisi.backend.serviceplan.dto.response.ServicePlanCalendarResponse.Day;
import com.okulservisi.backend.serviceplan.dto.response.ServicePlanCalendarResponse.Holiday;
import com.okulservisi.backend.serviceplan.dto.response.ServicePlanCalendarResponse.Kind;
import com.okulservisi.backend.serviceplan.dto.response.ServicePlanCalendarResponse.RouteRow;
import com.okulservisi.backend.serviceplan.entity.ServiceHoliday;
import com.okulservisi.backend.serviceplan.entity.ServicePlan;
import com.okulservisi.backend.serviceplan.repository.ServiceHolidayRepository;
import com.okulservisi.backend.serviceplan.repository.ServicePlanRepository;
import com.okulservisi.backend.trip.entity.Trip;
import com.okulservisi.backend.trip.repository.TripRepository;
import java.text.Collator;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * docs/API.md §33 "Aylık takvim". Sorgu sayısı sabit: güzergâhlar, ayın seferleri (ilişkileriyle), ayla kesişen planlar
 * (ilişkileriyle), ayın tatilleri. {@code PROJECTED}: ufuk dışı (ufkun son gününden sonra) ama aktif güzergâhın planı
 * o gün sefer öngörüyor ve gün tatil değil.
 */
@Service
@RequiredArgsConstructor
public class ServicePlanCalendarService {

    private final RouteRepository routeRepository;
    private final TripRepository tripRepository;
    private final ServicePlanRepository planRepository;
    private final ServiceHolidayRepository holidayRepository;
    private final ServicePlanGenerator generator;

    @Transactional(readOnly = true)
    public ServicePlanCalendarResponse calendar(YearMonth month) {
        LocalDate first = month.atDay(1);
        LocalDate last = month.atEndOfMonth();
        LocalDate horizonEnd = generator.horizonEnd(generator.today());

        Map<LocalDate, ServiceHoliday> holidays = new HashMap<>();
        holidayRepository.findByDateBetweenOrderByDateAsc(first, last).forEach(h -> holidays.put(h.getDate(), h));
        List<Day> days = new ArrayList<>();
        for (LocalDate d = first; !d.isAfter(last); d = d.plusDays(1)) {
            ServiceHoliday h = holidays.get(d);
            days.add(new Day(d, d.getDayOfWeek(), h == null ? null : new Holiday(h.getId(), h.getName())));
        }

        Map<String, List<Trip>> tripsByRouteDay = new HashMap<>();
        Set<Long> routesWithTrips = new HashSet<>();
        for (Trip trip : tripRepository.findByBusinessDateBetween(first, last)) {
            tripsByRouteDay.computeIfAbsent(trip.getRoute().getId() + "|" + trip.getBusinessDate(),
                    k -> new ArrayList<>()).add(trip);
            routesWithTrips.add(trip.getRoute().getId());
        }
        Map<Long, List<ServicePlan>> plansByRoute = new HashMap<>();
        for (ServicePlan plan : planRepository.findOverlapping(first, last)) {
            plansByRoute.computeIfAbsent(plan.getRoute().getId(), k -> new ArrayList<>()).add(plan);
        }

        Collator tr = Collator.getInstance(Locale.forLanguageTag("tr-TR"));
        List<Route> routes = routeRepository.findAll().stream()
                .filter(r -> r.isActive() || routesWithTrips.contains(r.getId()))
                .sorted(Comparator.comparing((Route r) -> r.getDirection() == RouteDirection.MORNING ? 0 : 1)
                        .thenComparing(Route::getTargetTime, Comparator.nullsLast(Comparator.<LocalTime>naturalOrder()))
                        .thenComparing(Route::getName, tr)
                        .thenComparing(Route::getId))
                .toList();

        Comparator<Trip> tripOrder = Comparator.comparing(Trip::getPlannedStartTime,
                Comparator.nullsLast(Comparator.<LocalTime>naturalOrder())).thenComparing(Trip::getId);
        List<RouteRow> rows = new ArrayList<>();
        for (Route route : routes) {
            List<ServicePlan> plans = plansByRoute.getOrDefault(route.getId(), List.of());
            List<Cell> cells = new ArrayList<>();
            for (LocalDate d = first; !d.isAfter(last); d = d.plusDays(1)) {
                List<Trip> trips = tripsByRouteDay.get(route.getId() + "|" + d);
                if (trips != null) {
                    trips.stream().sorted(tripOrder).forEach(t -> cells.add(tripCell(t)));
                    continue;
                }
                ServicePlan projected = null;
                if (route.isActive() && d.isAfter(horizonEnd) && !holidays.containsKey(d)) {
                    for (ServicePlan plan : plans) {
                        if (plan.runsOn(d)) {
                            projected = plan;
                            break;
                        }
                    }
                }
                cells.add(projected == null ? noneCell(d) : projectedCell(projected, d));
            }
            rows.add(new RouteRow(route.getId(), route.getName(), route.getDirection(), route.getTargetTime(), cells));
        }
        return new ServicePlanCalendarResponse(month.toString(), days, rows);
    }

    private static Cell tripCell(Trip t) {
        return new Cell(t.getBusinessDate(), Kind.TRIP, t.getId(), t.getStatus(), t.getPlannedStartTime(),
                t.getVehicle().getPlate(), t.getDriver().getUser().getFullName(),
                t.getHostess() == null ? null : t.getHostess().getUser().getFullName(), t.getServicePlanId(),
                t.isManuallyModified());
    }

    private static Cell projectedCell(ServicePlan p, LocalDate d) {
        return new Cell(d, Kind.PROJECTED, null, null, p.getPlannedStartTime(), p.getVehicle().getPlate(),
                p.getDriver().getUser().getFullName(),
                p.getHostess() == null ? null : p.getHostess().getUser().getFullName(), p.getId(), false);
    }

    private static Cell noneCell(LocalDate d) {
        return new Cell(d, Kind.NONE, null, null, null, null, null, null, null, null);
    }
}
