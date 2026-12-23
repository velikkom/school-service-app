package com.okulservisi.backend.serviceplan.service;

import com.okulservisi.backend.common.exception.BadRequestException;
import com.okulservisi.backend.common.exception.NotFoundException;
import com.okulservisi.backend.notification.entity.NotificationCategory;
import com.okulservisi.backend.notification.service.OperationalNotificationService;
import com.okulservisi.backend.serviceplan.dto.request.ServiceHolidayCreateRequest;
import com.okulservisi.backend.serviceplan.entity.ServiceHoliday;
import com.okulservisi.backend.serviceplan.repository.ServiceHolidayRepository;
import com.okulservisi.backend.serviceplan.repository.ServicePlanRepository;
import com.okulservisi.backend.trip.entity.Trip;
import com.okulservisi.backend.trip.policy.TripAudienceResolver;
import com.okulservisi.backend.trip.repository.TripRepository;
import com.okulservisi.backend.user.entity.User;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * docs/API.md §33 "Tatil takvimi". Tatil eklenince o günlerin plandan üretilmiş {@code PLANNED} seferleri (elle
 * değiştirilmiş olanlar dahil) kaldırılır ({@link PlanTripRemover}) ve etkilenen yolcu/veli/personele kişi başı tek
 * özet bildirim gider ({@code service-holiday:{id}:{userId}}; {@code id} = istekte oluşturulan ilk tatil kaydı).
 */
@Service
@RequiredArgsConstructor
public class ServiceHolidayService {

    private static final int MAX_DAYS = 60;

    private final ServiceHolidayRepository holidayRepository;
    private final ServicePlanRepository planRepository;
    private final TripRepository tripRepository;
    private final PlanTripRemover remover;
    private final ServicePlanGenerator generator;
    private final TripAudienceResolver audienceResolver;
    private final OperationalNotificationService notificationService;

    public record CreateResult(List<ServiceHoliday> created, List<LocalDate> skippedDates) {
    }

    @Transactional(readOnly = true)
    public List<ServiceHoliday> list(Integer year) {
        int y = year == null ? generator.today().getYear() : year;
        return holidayRepository.findByDateBetweenOrderByDateAsc(LocalDate.of(y, 1, 1), LocalDate.of(y, 12, 31));
    }

    @Transactional(isolation = Isolation.SERIALIZABLE)
    public CreateResult create(ServiceHolidayCreateRequest request) {
        LocalDate from = request.from();
        LocalDate to = request.to() == null ? from : request.to();
        if (to.isBefore(from)) {
            throw new BadRequestException("to, from'dan önce olamaz.");
        }
        if (ChronoUnit.DAYS.between(from, to) + 1 > MAX_DAYS) {
            throw new BadRequestException("Tek seferde en çok " + MAX_DAYS + " gün eklenebilir.");
        }
        String name = request.name().trim();
        if (name.isEmpty()) {
            throw new BadRequestException("Tatil adı zorunludur.");
        }
        Set<LocalDate> existing = new HashSet<>();
        holidayRepository.findByDateBetweenOrderByDateAsc(from, to).forEach(h -> existing.add(h.getDate()));
        List<ServiceHoliday> created = new ArrayList<>();
        List<LocalDate> skipped = new ArrayList<>();
        for (LocalDate date = from; !date.isAfter(to); date = date.plusDays(1)) {
            if (existing.contains(date)) {
                skipped.add(date);
            } else {
                created.add(new ServiceHoliday(date, name));
            }
        }
        created = holidayRepository.saveAllAndFlush(created);
        if (created.isEmpty()) {
            return new CreateResult(created, skipped);
        }

        // Geçmiş günlere tatil yazılabilir (kayıt amaçlı) ama geçmiş seferlere dokunulmaz, bildirim gitmez.
        LocalDate today = generator.today();
        List<LocalDate> dates = created.stream().map(ServiceHoliday::getDate).filter(d -> !d.isBefore(today)).toList();
        if (dates.isEmpty()) {
            return new CreateResult(created, skipped);
        }
        List<Trip> trips = remover.lockPlanned(tripRepository.findPlannedPlanTripIdsOn(dates),
                t -> t.getServicePlanId() != null);
        if (!trips.isEmpty()) {
            // Alıcılar kaldırmadan önce çözülür (yolcu listesi güzergâh + yön + tarihten).
            Map<Long, User> users = new LinkedHashMap<>();
            Map<Long, Set<LocalDate>> datesByUser = new LinkedHashMap<>();
            for (Trip trip : trips) {
                List<User> recipients = new ArrayList<>(audienceResolver.familyUsers(trip));
                recipients.addAll(audienceResolver.staffUsers(trip));
                for (User user : recipients) {
                    if (user == null) {
                        continue;
                    }
                    users.putIfAbsent(user.getId(), user);
                    datesByUser.computeIfAbsent(user.getId(), k -> new TreeSet<>()).add(trip.getBusinessDate());
                }
            }
            remover.remove(trips, "Tatil: " + name);
            Long holidayId = created.get(0).getId();
            for (Map.Entry<Long, Set<LocalDate>> entry : datesByUser.entrySet()) {
                User user = users.get(entry.getKey());
                notificationService.notify(List.of(user), NotificationCategory.OPERATIONS, "Servis yok",
                        ServicePlanLabels.days(entry.getValue()) + " (" + name + ") servis yok.",
                        "service-holiday:" + holidayId + ":" + user.getId(), ServicePlanLabels.links());
            }
        }
        return new CreateResult(created, skipped);
    }

    /** {@code 204}; gün ufuk içindeyse plan üretimi aynı işlemde hemen çalışır. */
    @Transactional(isolation = Isolation.SERIALIZABLE)
    public void delete(Long id) {
        ServiceHoliday holiday = holidayRepository.findById(id)
                .orElseThrow(() -> NotFoundException.of("Tatil", id));
        LocalDate date = holiday.getDate();
        holidayRepository.delete(holiday);
        holidayRepository.flush();
        LocalDate today = generator.today();
        if (!date.isBefore(today) && !date.isAfter(generator.horizonEnd(today))) {
            generator.generate(planRepository.findOverlapping(date, date), date, date);
        }
    }
}
