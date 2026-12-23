package com.okulservisi.backend.serviceplan.service;

import com.okulservisi.backend.notification.entity.NotificationCategory;
import com.okulservisi.backend.notification.service.OperationalNotificationService;
import com.okulservisi.backend.route.entity.Route;
import com.okulservisi.backend.serviceplan.dto.response.SkippedPlanDay;
import com.okulservisi.backend.serviceplan.entity.ServiceHoliday;
import com.okulservisi.backend.serviceplan.entity.ServicePlan;
import com.okulservisi.backend.serviceplan.repository.ServiceHolidayRepository;
import com.okulservisi.backend.serviceplan.repository.ServicePlanRepository;
import com.okulservisi.backend.trip.entity.Trip;
import com.okulservisi.backend.trip.entity.TripStatus;
import com.okulservisi.backend.trip.policy.TripAudienceResolver;
import com.okulservisi.backend.trip.repository.TripRepository;
import com.okulservisi.backend.trip.service.TripCrewRules;
import com.okulservisi.backend.user.entity.User;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * docs/API.md §33 "Üretim": ufuk = bugün (Europe/Istanbul) + {@code app.service-plan.horizon-days} − 1 gün. Bir tarih
 * için sefer üretilir ⇔ plan o tarihte geçerli, gün {@code weekdays}'te, tarih tatil değil, güzergâh aktif ve bu plana
 * bağlı (iptal dahil) sefer yok. Personel çakışması (§9) olan gün atlanır ve aktif ADMIN'lere bir kez bildirilir
 * ({@code service-plan:{planId}:skip:{date}}). Üretilen seferler için §28 "Sefer oluşturuldu" bildirimi YAZILMAZ.
 *
 * <p>Sorgular aralık başına sabittir (planlar, tatiller, mevcut plan günleri, plan dışı seferler, çakışma adayları);
 * güzergâh saatleri çağrı ömürlü önbellekte (N+1 yok).
 */
@Component
@RequiredArgsConstructor
public class ServicePlanGenerator {

    private final ServicePlanRepository planRepository;
    private final ServiceHolidayRepository holidayRepository;
    private final TripRepository tripRepository;
    private final TripCrewRules crewRules;
    private final TripAudienceResolver audienceResolver;
    private final OperationalNotificationService notificationService;
    private final Clock clock;

    @Value("${app.service-plan.horizon-days:14}")
    private int horizonDays = 14;

    public record Result(int created, List<SkippedPlanDay> skipped) {
        public static Result empty() {
            return new Result(0, List.of());
        }
    }

    public LocalDate today() {
        return LocalDate.now(clock.withZone(ServicePlanLabels.ZONE));
    }

    /** Ufkun son günü (dahil). */
    public LocalDate horizonEnd(LocalDate today) {
        return today.plusDays(Math.max(1, horizonDays) - 1L);
    }

    /** Zamanlayıcı ve "Şimdi oluştur": tüm planlar için ufku doldurur. */
    @Transactional(isolation = Isolation.SERIALIZABLE)
    public Result run(LocalDate today) {
        LocalDate end = horizonEnd(today);
        return generate(planRepository.findOverlapping(today, end), today, end);
    }

    /** Çağıranın transaction'ında verilen planlar için {@code [from, to]} aralığını doldurur. */
    @Transactional(propagation = Propagation.MANDATORY)
    public Result generate(Collection<ServicePlan> plans, LocalDate from, LocalDate to) {
        if (from.isAfter(to)) {
            return Result.empty();
        }
        List<ServicePlan> active = plans.stream()
                .filter(p -> p.getRoute().isActive())
                .filter(p -> !p.getValidFrom().isAfter(to) && (p.getValidTo() == null || !p.getValidTo().isBefore(from)))
                .sorted(Comparator.comparing(ServicePlan::getId))
                .toList();
        if (active.isEmpty()) {
            return Result.empty();
        }
        Set<LocalDate> holidays = new HashSet<>();
        for (ServiceHoliday holiday : holidayRepository.findByDateBetweenOrderByDateAsc(from, to)) {
            holidays.add(holiday.getDate());
        }
        Set<String> planDays = new HashSet<>();
        for (Object[] row : tripRepository.findPlanDays(active.stream().map(ServicePlan::getId).toList(), from, to)) {
            planDays.add(row[0] + "|" + row[1]);
        }
        Set<String> manualRouteDays = new HashSet<>();
        for (Object[] row : tripRepository.findManualRouteDays(
                active.stream().map(p -> p.getRoute().getId()).distinct().toList(), from, to, TripStatus.CANCELLED)) {
            manualRouteDays.add(row[0] + "|" + row[1]);
        }
        Map<LocalDate, List<Trip>> sameDay = new HashMap<>();
        for (Trip trip : tripRepository.findByBusinessDateBetweenAndStatusNot(from, to, TripStatus.CANCELLED)) {
            sameDay.computeIfAbsent(trip.getBusinessDate(), d -> new ArrayList<>()).add(trip);
        }
        TripCrewRules.RouteTimes cache = crewRules.newCache();

        int created = 0;
        List<SkippedPlanDay> skipped = new ArrayList<>();
        for (ServicePlan plan : active) {
            Route route = plan.getRoute();
            LocalDate start = plan.getValidFrom().isAfter(from) ? plan.getValidFrom() : from;
            LocalDate end = plan.getValidTo() != null && plan.getValidTo().isBefore(to) ? plan.getValidTo() : to;
            for (LocalDate date = start; !date.isAfter(end); date = date.plusDays(1)) {
                if (!plan.runsOn(date) || holidays.contains(date)
                        || planDays.contains(plan.getId() + "|" + date)
                        // Uygulama kararı: o güzergâh+gün için elle açılmış (plan dışı) sefer varsa çift sefer üretilmez.
                        || manualRouteDays.contains(route.getId() + "|" + date)) {
                    continue;
                }
                String reason = inactiveReason(plan);
                if (reason == null) {
                    reason = crewRules.findConflict(null, route.getDirection(), route, plan.getPlannedStartTime(),
                            plan.getVehicle().getId(), plan.getDriver().getId(),
                            plan.getHostess() == null ? null : plan.getHostess().getId(),
                            sameDay.getOrDefault(date, List.of()), cache);
                }
                if (reason != null) {
                    skipped.add(new SkippedPlanDay(plan.getId(), route.getName(), date, reason));
                    notifySkip(plan, date, reason);
                    continue;
                }
                Trip trip = newTrip(plan, date);
                tripRepository.save(trip);
                sameDay.computeIfAbsent(date, d -> new ArrayList<>()).add(trip);
                planDays.add(plan.getId() + "|" + date);
                created++;
            }
        }
        tripRepository.flush();
        return new Result(created, skipped);
    }

    private static Trip newTrip(ServicePlan plan, LocalDate date) {
        Trip trip = new Trip();
        trip.setRoute(plan.getRoute());
        trip.setVehicle(plan.getVehicle());
        trip.setDriver(plan.getDriver());
        trip.setHostess(plan.getHostess());
        trip.setBusinessDate(date);
        trip.setDirection(plan.getRoute().getDirection());
        trip.setPlannedStartTime(plan.getPlannedStartTime());
        trip.setStatus(TripStatus.PLANNED);
        trip.setServicePlanId(plan.getId());
        trip.setManuallyModified(false);
        return trip;
    }

    private static String inactiveReason(ServicePlan plan) {
        if (!plan.getVehicle().isActive()) {
            return "Planın aracı pasif.";
        }
        if (!plan.getDriver().isActive()) {
            return "Planın şoförü pasif.";
        }
        if (plan.getHostess() != null && !plan.getHostess().isActive()) {
            return "Planın hostesi pasif.";
        }
        return null;
    }

    private void notifySkip(ServicePlan plan, LocalDate date, String reason) {
        List<User> admins = audienceResolver.adminUsers();
        notificationService.notify(admins, NotificationCategory.OPERATIONS, "Servis planı: sefer oluşturulamadı",
                ServicePlanLabels.route(plan.getRoute()) + ": " + ServicePlanLabels.day(date)
                        + " seferi oluşturulamadı. " + reason,
                "service-plan:" + plan.getId() + ":skip:" + date, ServicePlanLabels.ADMIN_LINK);
    }
}
