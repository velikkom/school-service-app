package com.okulservisi.backend.serviceplan.service;

import com.okulservisi.backend.common.exception.BadRequestException;
import com.okulservisi.backend.common.exception.ConflictException;
import com.okulservisi.backend.common.exception.NotFoundException;
import com.okulservisi.backend.driver.entity.Driver;
import com.okulservisi.backend.driver.repository.DriverRepository;
import com.okulservisi.backend.hostess.entity.Hostess;
import com.okulservisi.backend.hostess.repository.HostessRepository;
import com.okulservisi.backend.notification.entity.NotificationCategory;
import com.okulservisi.backend.notification.service.OperationalNotificationService;
import com.okulservisi.backend.route.entity.Route;
import com.okulservisi.backend.route.repository.RouteRepository;
import com.okulservisi.backend.serviceplan.dto.request.ServicePlanCreateRequest;
import com.okulservisi.backend.serviceplan.dto.request.ServicePlanUpdateRequest;
import com.okulservisi.backend.serviceplan.dto.response.SkippedPlanDay;
import com.okulservisi.backend.serviceplan.entity.ServiceHoliday;
import com.okulservisi.backend.serviceplan.entity.ServicePlan;
import com.okulservisi.backend.serviceplan.entity.Weekdays;
import com.okulservisi.backend.serviceplan.repository.ServiceHolidayRepository;
import com.okulservisi.backend.serviceplan.repository.ServicePlanRepository;
import com.okulservisi.backend.trip.dto.request.TripCreateRequest;
import com.okulservisi.backend.trip.entity.Trip;
import com.okulservisi.backend.trip.entity.TripStatus;
import com.okulservisi.backend.trip.policy.TripAudienceResolver;
import com.okulservisi.backend.trip.repository.TripRepository;
import com.okulservisi.backend.trip.service.TripCrewRules;
import com.okulservisi.backend.trip.service.TripLabels;
import com.okulservisi.backend.trip.service.TripService;
import com.okulservisi.backend.user.entity.User;
import com.okulservisi.backend.vehicle.entity.Vehicle;
import com.okulservisi.backend.vehicle.repository.VehicleRepository;
import java.text.Collator;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.hibernate.Hibernate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * docs/API.md §33 "Plan", "Plan güncelleme etkisi", plan silme ve tek gün oluşturma. Yazan işlemler SERIALIZABLE
 * (kesişme denetimi + sefer çakışması); kilit sırası: plan satırı → seferler (id sırasıyla).
 */
@Service
@RequiredArgsConstructor
public class ServicePlanService {

    private static final LocalDate OPEN_END = LocalDate.of(9999, 12, 31);

    private final ServicePlanRepository planRepository;
    private final ServiceHolidayRepository holidayRepository;
    private final RouteRepository routeRepository;
    private final VehicleRepository vehicleRepository;
    private final DriverRepository driverRepository;
    private final HostessRepository hostessRepository;
    private final TripRepository tripRepository;
    private final TripService tripService;
    private final TripCrewRules crewRules;
    private final TripAudienceResolver audienceResolver;
    private final OperationalNotificationService notificationService;
    private final ServicePlanGenerator generator;
    private final PlanTripRemover remover;

    public record UpdateResult(ServicePlan plan, int updatedTrips, int removedTrips, int createdTrips,
            List<SkippedPlanDay> skipped) {
    }

    // ---------------------------------------------------------------- okuma

    @Transactional(readOnly = true)
    public List<ServicePlan> list(Long routeId, LocalDate activeOn) {
        Collator tr = Collator.getInstance(Locale.forLanguageTag("tr-TR"));
        return planRepository.findAllWithRelations().stream()
                .filter(p -> routeId == null || p.getRoute().getId().equals(routeId))
                .filter(p -> activeOn == null || p.validOn(activeOn))
                .sorted(Comparator.comparing((ServicePlan p) -> p.getRoute().getName(), tr)
                        .thenComparing(ServicePlan::getValidFrom)
                        .thenComparing(ServicePlan::getId))
                .toList();
    }

    @Transactional(readOnly = true)
    public ServicePlan get(Long id) {
        return planRepository.findById(id).orElseThrow(() -> NotFoundException.of("Servis planı", id));
    }

    // ---------------------------------------------------------------- oluşturma

    @Transactional(isolation = Isolation.SERIALIZABLE)
    public ServicePlan create(ServicePlanCreateRequest request) {
        Route route = routeRepository.findById(request.routeId())
                .orElseThrow(() -> new BadRequestException("Belirtilen routeId'ye sahip güzergâh bulunamadı."));
        if (!route.isActive()) {
            throw new BadRequestException("Güzergâh pasif.");
        }
        ServicePlan plan = new ServicePlan();
        plan.setRoute(route);
        plan.setVehicle(activeVehicle(request.vehicleId()));
        plan.setDriver(activeDriver(request.driverId()));
        plan.setHostess(request.hostessId() == null ? null : activeHostess(request.hostessId()));
        plan.setPlannedStartTime(request.plannedStartTime());
        plan.setWeekdays(mask(request.weekdays()));
        plan.setValidFrom(request.validFrom());
        plan.setValidTo(request.validTo());
        assertRange(plan);
        assertNoPlanOverlap(plan);

        ServicePlan saved = planRepository.saveAndFlush(plan);
        LocalDate today = generator.today();
        generator.generate(List.of(saved), today, generator.horizonEnd(today));

        // §33 "Plan oluşturuldu": planın şoför/hostesi.
        LocalDate first = firstRunDay(saved, today);
        int version = saved.getVersion() == null ? 0 : saved.getVersion();
        String timePart = saved.getPlannedStartTime() == null ? ""
                : ", kalkış " + TripLabels.time(saved.getPlannedStartTime());
        String body = ServicePlanLabels.route(route) + ": " + ServicePlanLabels.fromDay(first) + " "
                + Weekdays.shortLabel(saved.weekdayMask()) + " günleri; araç " + saved.getVehicle().getPlate()
                + timePart + ".";
        for (User staff : staffUsers(saved.getDriver(), saved.getHostess())) {
            notificationService.notify(List.of(staff), NotificationCategory.OPERATIONS, "Servis planına atandınız",
                    body, "service-plan:" + saved.getId() + ":v" + version + ":staff:" + staff.getId(),
                    ServicePlanLabels.links());
        }
        return initializeView(saved);
    }

    // ---------------------------------------------------------------- güncelleme

    @Transactional(isolation = Isolation.SERIALIZABLE)
    public UpdateResult update(Long id, ServicePlanUpdateRequest request) {
        if (Boolean.TRUE.equals(request.removeHostess()) && request.hostessId() != null) {
            throw new BadRequestException("hostessId ve removeHostess birlikte gönderilemez.");
        }
        if (Boolean.TRUE.equals(request.clearValidTo()) && request.validTo() != null) {
            throw new BadRequestException("validTo ve clearValidTo birlikte gönderilemez.");
        }
        if (request.weekdays() != null && mask(request.weekdays()) == 0) {
            throw new BadRequestException("En az bir hafta günü seçilmelidir.");
        }
        ServicePlan plan = planRepository.findByIdForUpdate(id)
                .orElseThrow(() -> NotFoundException.of("Servis planı", id));
        if (request.routeId() != null && !request.routeId().equals(plan.getRoute().getId())) {
            throw new BadRequestException("Planın güzergâhı değiştirilemez; yeni plan oluşturun.");
        }
        int previousVersion = plan.getVersion() == null ? 0 : plan.getVersion();
        Vehicle previousVehicle = plan.getVehicle();
        Driver previousDriver = plan.getDriver();
        Hostess previousHostess = plan.getHostess();
        LocalTime previousTime = plan.getPlannedStartTime();
        int previousMask = plan.weekdayMask();
        LocalDate previousFrom = plan.getValidFrom();
        LocalDate previousTo = plan.getValidTo();

        if (request.vehicleId() != null && !request.vehicleId().equals(previousVehicle.getId())) {
            plan.setVehicle(activeVehicle(request.vehicleId()));
        }
        if (request.driverId() != null && !request.driverId().equals(previousDriver.getId())) {
            plan.setDriver(activeDriver(request.driverId()));
        }
        if (Boolean.TRUE.equals(request.removeHostess())) {
            plan.setHostess(null);
        } else if (request.hostessId() != null
                && (previousHostess == null || !request.hostessId().equals(previousHostess.getId()))) {
            plan.setHostess(activeHostess(request.hostessId()));
        }
        if (request.plannedStartTime() != null) {
            plan.setPlannedStartTime(request.plannedStartTime());
        }
        if (request.weekdays() != null) {
            plan.setWeekdays(mask(request.weekdays()));
        }
        if (request.validFrom() != null) {
            plan.setValidFrom(request.validFrom());
        }
        if (Boolean.TRUE.equals(request.clearValidTo())) {
            plan.setValidTo(null);
        } else if (request.validTo() != null) {
            plan.setValidTo(request.validTo());
        }
        assertRange(plan);

        boolean vehicleChanged = !previousVehicle.getId().equals(plan.getVehicle().getId());
        boolean driverChanged = !previousDriver.getId().equals(plan.getDriver().getId());
        boolean hostessChanged = !Objects.equals(idOf(previousHostess), idOf(plan.getHostess()));
        boolean timeChanged = !Objects.equals(previousTime, plan.getPlannedStartTime());
        boolean weekdaysChanged = previousMask != plan.weekdayMask();
        boolean rangeChanged = !previousFrom.equals(plan.getValidFrom()) || !Objects.equals(previousTo, plan.getValidTo());
        boolean crewChanged = vehicleChanged || driverChanged || hostessChanged || timeChanged;
        boolean scheduleChanged = weekdaysChanged || rangeChanged;
        if (!crewChanged && !scheduleChanged) {
            return new UpdateResult(initializeView(plan), 0, 0, 0, List.of());
        }
        assertNoPlanOverlap(plan);
        ServicePlan saved = planRepository.saveAndFlush(plan);

        LocalDate today = generator.today();
        List<Trip> trips = remover.lockPlanned(tripRepository.findPlannedIdsByPlanFrom(saved.getId(), today),
                t -> !t.isManuallyModified() && saved.getId().equals(t.getServicePlanId()));

        int removed = 0;
        if (scheduleChanged) {
            List<Trip> notMatching = trips.stream().filter(t -> !saved.runsOn(t.getBusinessDate())).toList();
            removed = remover.remove(notMatching, "Servis planı değişti");
            trips = trips.stream().filter(t -> saved.runsOn(t.getBusinessDate())).toList();
        }

        int updated = 0;
        List<SkippedPlanDay> skipped = new ArrayList<>();
        if (crewChanged && !trips.isEmpty()) {
            LocalDate min = trips.stream().map(Trip::getBusinessDate).min(LocalDate::compareTo).orElseThrow();
            LocalDate max = trips.stream().map(Trip::getBusinessDate).max(LocalDate::compareTo).orElseThrow();
            Map<LocalDate, List<Trip>> sameDay = new HashMap<>();
            for (Trip t : tripRepository.findByBusinessDateBetweenAndStatusNot(min, max, TripStatus.CANCELLED)) {
                sameDay.computeIfAbsent(t.getBusinessDate(), d -> new ArrayList<>()).add(t);
            }
            TripCrewRules.RouteTimes cache = crewRules.newCache();
            Long hostessId = idOf(saved.getHostess());
            for (Trip trip : trips) {
                String conflict = crewRules.findConflict(trip.getId(), trip.getDirection(), trip.getRoute(),
                        saved.getPlannedStartTime(), saved.getVehicle().getId(), saved.getDriver().getId(), hostessId,
                        sameDay.getOrDefault(trip.getBusinessDate(), List.of()), cache);
                if (conflict != null) {
                    skipped.add(new SkippedPlanDay(saved.getId(), saved.getRoute().getName(), trip.getBusinessDate(),
                            conflict));
                    continue;
                }
                trip.setVehicle(saved.getVehicle());
                trip.setDriver(saved.getDriver());
                trip.setHostess(saved.getHostess());
                trip.setPlannedStartTime(saved.getPlannedStartTime());
                updated++;
            }
            tripRepository.flush();
        }

        ServicePlanGenerator.Result generated = generator.generate(List.of(saved), today, generator.horizonEnd(today));
        skipped.addAll(generated.skipped());

        notifyPlanChanged(saved, previousVersion, today, previousDriver, previousHostess, vehicleChanged, driverChanged,
                hostessChanged, timeChanged, weekdaysChanged, rangeChanged);
        return new UpdateResult(initializeView(saved), updated, removed, generated.created(), skipped);
    }

    // ---------------------------------------------------------------- silme

    /**
     * §33 {@code DELETE}: plan bitirilir. Uygulama kararı: {@code validFrom >= bugün} ise plan silinir (spec
     * {@code >}; {@code validFrom = bugün} iken {@code validTo = dün} DB kısıtını ihlal ederdi), değilse
     * {@code validTo = dün}. Bugünden itibaren plandan üretilmiş, elle değiştirilmemiş PLANNED seferler kaldırılır.
     */
    @Transactional(isolation = Isolation.SERIALIZABLE)
    public void delete(Long id) {
        ServicePlan plan = planRepository.findByIdForUpdate(id)
                .orElseThrow(() -> NotFoundException.of("Servis planı", id));
        LocalDate today = generator.today();
        int previousVersion = plan.getVersion() == null ? 0 : plan.getVersion();
        List<Trip> trips = remover.lockPlanned(tripRepository.findPlannedIdsByPlanFrom(plan.getId(), today),
                t -> !t.isManuallyModified() && plan.getId().equals(t.getServicePlanId()));
        int removed = remover.remove(trips, "Servis planı değişti");

        boolean stillRelevant = plan.getValidTo() == null || !plan.getValidTo().isBefore(today);
        if (stillRelevant) {
            // Uygulama kararı: plan sona erdiğinde planın personeline kısa bilgi (yolculara gönderilmez).
            String body = ServicePlanLabels.route(plan.getRoute()) + ": servis planı "
                    + ServicePlanLabels.fromDay(plan.getValidFrom().isAfter(today) ? plan.getValidFrom() : today)
                    + " sona erdi" + (removed > 0 ? "; planlı " + removed + " sefer kaldırıldı." : ".");
            for (User staff : staffUsers(plan.getDriver(), plan.getHostess())) {
                notificationService.notify(List.of(staff), NotificationCategory.OPERATIONS, "Servis planı sona erdi",
                        body, "service-plan:" + plan.getId() + ":v" + previousVersion + ":" + staff.getId(),
                        ServicePlanLabels.links());
            }
        }

        if (!plan.getValidFrom().isBefore(today)) {
            planRepository.delete(plan);
        } else if (stillRelevant) {
            plan.setValidTo(today.minusDays(1));
            planRepository.save(plan);
        }
        planRepository.flush();
    }

    // ---------------------------------------------------------------- tek gün oluşturma

    /** §33 {@code POST /api/service-plans/{id}/trips}: ufuk dışı (veya kaldırılmış) bir gün için seferi hemen açar. */
    @Transactional(isolation = Isolation.SERIALIZABLE)
    public Trip createTripForDay(Long id, LocalDate date) {
        ServicePlan plan = planRepository.findById(id).orElseThrow(() -> NotFoundException.of("Servis planı", id));
        LocalDate today = generator.today();
        if (date.isBefore(today)) {
            throw new BadRequestException("Geçmiş bir gün için sefer oluşturulamaz.");
        }
        if (!plan.runsOn(date)) {
            throw new BadRequestException("Plan bu gün için sefer öngörmüyor.");
        }
        if (!plan.getRoute().isActive()) {
            throw new BadRequestException("Güzergâh pasif.");
        }
        String inactive = ServicePlanGenerator.inactiveReason(plan);
        if (inactive != null) {
            throw new BadRequestException(inactive);
        }
        for (ServiceHoliday holiday : holidayRepository.findByDateBetweenOrderByDateAsc(date, date)) {
            throw new ConflictException("Bu gün tatil: " + holiday.getName() + ".");
        }
        if (tripRepository.existsByServicePlanIdAndBusinessDateAndStatusNot(plan.getId(), date, TripStatus.CANCELLED)) {
            throw new ConflictException("Bu gün için plandan oluşturulmuş sefer zaten var.");
        }
        // Tek, açıkça istenen sefer: §28 "Sefer oluşturuldu" bildirimi (TripService.create) gider.
        Trip trip = tripService.create(new TripCreateRequest(plan.getRoute().getId(), plan.getVehicle().getId(),
                plan.getDriver().getId(), idOf(plan.getHostess()), date, plan.getRoute().getDirection(),
                plan.getPlannedStartTime()));
        trip.setServicePlanId(plan.getId());
        trip.setManuallyModified(false);
        return tripService.initializeView(tripRepository.saveAndFlush(trip));
    }

    // ---------------------------------------------------------------- yardımcılar

    /** {@code open-in-view: false}: mapper'ın okuduğu ilişkileri transaction kapanmadan yükler. */
    private static ServicePlan initializeView(ServicePlan plan) {
        Hibernate.initialize(plan.getRoute());
        Hibernate.initialize(plan.getVehicle());
        Hibernate.initialize(plan.getDriver());
        Hibernate.initialize(plan.getDriver().getUser());
        if (plan.getHostess() != null) {
            Hibernate.initialize(plan.getHostess());
            Hibernate.initialize(plan.getHostess().getUser());
        }
        return plan;
    }

    private void notifyPlanChanged(ServicePlan plan, int previousVersion, LocalDate today, Driver previousDriver,
            Hostess previousHostess, boolean vehicleChanged, boolean driverChanged, boolean hostessChanged,
            boolean timeChanged, boolean weekdaysChanged, boolean rangeChanged) {
        LocalDate first = firstRunDay(plan, today);
        List<String> parts = new ArrayList<>();
        if (driverChanged) {
            parts.add("şoför " + plan.getDriver().getUser().getFullName());
        }
        if (hostessChanged) {
            parts.add(plan.getHostess() == null ? "hostes yok" : "hostes " + plan.getHostess().getUser().getFullName());
        }
        if (vehicleChanged) {
            parts.add("araç " + plan.getVehicle().getPlate());
        }
        if (timeChanged) {
            parts.add("kalkış " + TripLabels.time(plan.getPlannedStartTime()));
        }
        if (weekdaysChanged) {
            parts.add("günler " + Weekdays.shortLabel(plan.weekdayMask()));
        }
        if (rangeChanged) {
            parts.add(plan.getValidTo() == null ? "bitiş tarihi yok"
                    : "son gün " + ServicePlanLabels.day(plan.getValidTo()));
        }
        String routeLabel = ServicePlanLabels.route(plan.getRoute());
        String body = routeLabel + ": " + ServicePlanLabels.fromDay(first) + " " + String.join(", ", parts) + ".";
        String keyPrefix = "service-plan:" + plan.getId() + ":v" + previousVersion + ":";

        Map<Long, User> current = new LinkedHashMap<>();
        staffUsers(plan.getDriver(), plan.getHostess()).forEach(u -> current.put(u.getId(), u));
        for (User old : staffUsers(previousDriver, previousHostess)) {
            if (!current.containsKey(old.getId())) {
                notificationService.notify(List.of(old), NotificationCategory.OPERATIONS, "Servis planı değişti",
                        routeLabel + ": " + ServicePlanLabels.fromDay(first) + " bu serviste göreviniz yok.",
                        keyPrefix + old.getId(), ServicePlanLabels.links());
            }
        }
        for (User staff : current.values()) {
            notificationService.notify(List.of(staff), NotificationCategory.OPERATIONS, "Servis planı değişti", body,
                    keyPrefix + staff.getId(), ServicePlanLabels.links());
        }
        if (vehicleChanged || driverChanged || hostessChanged || timeChanged) {
            for (User user : audienceResolver.familyUsers(plan.getRoute().getId(), plan.getRoute().getDirection(),
                    first)) {
                if (current.containsKey(user.getId())) {
                    continue;
                }
                notificationService.notify(List.of(user), NotificationCategory.OPERATIONS, "Servis bilgisi değişti",
                        body, keyPrefix + user.getId(), ServicePlanLabels.links());
            }
        }
    }

    /** "O gün" = planın bugünden (veya başlangıcından) itibaren sefer öngördüğü ilk gün (en çok bir yıl ileri). */
    private LocalDate firstRunDay(ServicePlan plan, LocalDate today) {
        LocalDate start = plan.getValidFrom().isAfter(today) ? plan.getValidFrom() : today;
        for (int i = 0; i < 366; i++) {
            LocalDate date = start.plusDays(i);
            if (plan.getValidTo() != null && date.isAfter(plan.getValidTo())) {
                break;
            }
            if (plan.runsOn(date)) {
                return date;
            }
        }
        return start;
    }

    /**
     * §33 kesişme kuralları: aynı güzergâhta tarih aralığı VE hafta günleri kesişen iki plan olamaz; aynı
     * araç/şoför/hostes kesişen tarih + gün + saat aralığında (§9 Sprint 10 aralık kuralı) iki plana konamaz.
     */
    private void assertNoPlanOverlap(ServicePlan plan) {
        LocalDate to = plan.getValidTo() == null ? OPEN_END : plan.getValidTo();
        TripCrewRules.RouteTimes cache = crewRules.newCache();
        TripCrewRules.Window mine = null;
        boolean mineComputed = false;
        Long hostessId = idOf(plan.getHostess());
        for (ServicePlan other : planRepository.findOverlapping(plan.getValidFrom(), to)) {
            if (other.getId().equals(plan.getId()) || (other.weekdayMask() & plan.weekdayMask()) == 0) {
                continue;
            }
            if (other.getRoute().getId().equals(plan.getRoute().getId())) {
                throw new ConflictException("Bu güzergâhta tarih aralığı ve günleri kesişen başka bir plan var.");
            }
            boolean sameVehicle = other.getVehicle().getId().equals(plan.getVehicle().getId());
            boolean sameDriver = other.getDriver().getId().equals(plan.getDriver().getId());
            boolean sameHostess = hostessId != null && hostessId.equals(idOf(other.getHostess()));
            if (!sameVehicle && !sameDriver && !sameHostess) {
                continue;
            }
            if (!mineComputed) {
                mine = crewRules.windowOf(plan.getRoute(), plan.getPlannedStartTime(), cache);
                mineComputed = true;
            }
            TripCrewRules.Window theirs = crewRules.windowOf(other.getRoute(), other.getPlannedStartTime(), cache);
            if (!crewRules.clashes(mine, plan.getRoute().getDirection(), theirs, other.getRoute().getDirection())) {
                continue;
            }
            String who = sameVehicle ? "Bu araç" : sameDriver ? "Bu şoför" : "Bu hostes";
            throw new ConflictException(who + ", kesişen gün ve saatlerde \"" + other.getRoute().getName()
                    + "\" güzergâhının planında.");
        }
    }

    private static void assertRange(ServicePlan plan) {
        if (plan.getValidTo() != null && plan.getValidTo().isBefore(plan.getValidFrom())) {
            throw new BadRequestException("validTo, validFrom'dan önce olamaz.");
        }
    }

    private static short mask(List<DayOfWeek> weekdays) {
        short mask = Weekdays.toMask(weekdays);
        if (mask == 0) {
            throw new BadRequestException("En az bir hafta günü seçilmelidir.");
        }
        return mask;
    }

    private Vehicle activeVehicle(Long id) {
        Vehicle vehicle = vehicleRepository.findById(id)
                .orElseThrow(() -> new BadRequestException("Belirtilen vehicleId'ye sahip araç bulunamadı."));
        if (!vehicle.isActive()) {
            throw new BadRequestException("Araç pasif.");
        }
        return vehicle;
    }

    private Driver activeDriver(Long id) {
        Driver driver = driverRepository.findById(id)
                .orElseThrow(() -> new BadRequestException("Belirtilen driverId'ye sahip şoför bulunamadı."));
        if (!driver.isActive()) {
            throw new BadRequestException("Şoför pasif.");
        }
        return driver;
    }

    private Hostess activeHostess(Long id) {
        Hostess hostess = hostessRepository.findById(id)
                .orElseThrow(() -> new BadRequestException("Belirtilen hostessId'ye sahip hostes bulunamadı."));
        if (!hostess.isActive()) {
            throw new BadRequestException("Hostes pasif.");
        }
        return hostess;
    }

    private static List<User> staffUsers(Driver driver, Hostess hostess) {
        List<User> users = new ArrayList<>();
        if (driver != null) {
            users.add(driver.getUser());
        }
        if (hostess != null && (driver == null || !hostess.getUser().getId().equals(driver.getUser().getId()))) {
            users.add(hostess.getUser());
        }
        return users;
    }

    private static Long idOf(Hostess hostess) {
        return hostess == null ? null : hostess.getId();
    }
}
