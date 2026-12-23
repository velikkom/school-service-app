package com.okulservisi.backend.trip.service;

import com.okulservisi.backend.notification.entity.NotificationCategory;
import com.okulservisi.backend.notification.service.NotificationLinks;
import com.okulservisi.backend.notification.service.OperationalNotificationService;
import com.okulservisi.backend.tracking.entity.VehicleLocation;
import com.okulservisi.backend.tracking.repository.VehicleLocationRepository;
import com.okulservisi.backend.trip.entity.Trip;
import com.okulservisi.backend.trip.entity.TripStatus;
import com.okulservisi.backend.trip.policy.TripAudienceResolver;
import com.okulservisi.backend.trip.repository.TripRepository;
import com.okulservisi.backend.user.entity.User;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * docs/API.md §28 zamanlanmış operasyon bildirimleri (Europe/Istanbul; {@code @EnableScheduling}
 * {@code BackendApplication}'da). Saat enjekte edilen {@link Clock} bean'inden okunur
 * ({@code ClockConfig}); testler ya {@code Clock} bean'ini değiştirir ya da açık zaman/tarih alan
 * aşırı yüklemeleri doğrudan çağırır. Tüm olaylar deterministik {@code event_key} ile tekrar etmez,
 * dolayısıyla metotlar istenildiği kadar yeniden çalıştırılabilir.
 *
 * <p>Sprint 13 B6: {@code @Scheduled} metotlar {@code void}'dir; sonuç (yeni bildirim sayısı) döndüren iş mantığı
 * zaman/tarih parametreli aşırı yüklemelerdedir ({@link #sendStaffDailyReminders(LocalDate)},
 * {@link #checkLateStarts(Instant)}, {@link #checkGpsLost(Instant)}).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TripNotificationScheduler {

    public static final ZoneId ZONE = ZoneId.of("Europe/Istanbul");

    /** Planlanan kalkıştan bu kadar sonra hâlâ PLANNED ise "geç başladı". */
    public static final Duration LATE_START_GRACE = Duration.ofMinutes(15);

    /** IN_PROGRESS seferde son konum bundan eskiyse (veya başlangıçtan bu kadar sonra hiç konum yoksa) "GPS kayıp". */
    public static final Duration GPS_LOST_AFTER = Duration.ofMinutes(5);

    private final TripRepository tripRepository;
    private final VehicleLocationRepository vehicleLocationRepository;
    private final TripAudienceResolver audienceResolver;
    private final OperationalNotificationService notificationService;
    private final Clock clock;

    /**
     * Zamanlanmış (cron) tetiklemeleri kapatır; açık tarih/zaman alan aşırı yüklemeler etkilenmez. Testlerde
     * arka plan çalıştırmasının bildirim sayımlarını bozmaması için {@code false} yapılabilir.
     */
    @Value("${app.notifications.scheduler.enabled:true}")
    private boolean cronEnabled = true;

    // ---------------------------------------------------------------- personel: ertesi gün hatırlatması

    /** Her gün 19:00: ertesi gün (takvim günü) PLANNED seferi olan her şoför/hostese tek özet bildirim. */
    @Scheduled(cron = "0 0 19 * * *", zone = "Europe/Istanbul")
    @Transactional
    public void sendStaffDailyReminders() {
        if (!cronEnabled) {
            return;
        }
        sendStaffDailyReminders(LocalDate.now(clock.withZone(ZONE)).plusDays(1));
    }

    /**
     * @param date hatırlatılan gün (seferlerin {@code businessDate}'i).
     * @return yeni yazılan bildirim sayısı.
     */
    @Transactional
    public int sendStaffDailyReminders(LocalDate date) {
        List<Trip> trips = new ArrayList<>(tripRepository.findByBusinessDateAndStatus(date, TripStatus.PLANNED));
        trips.sort(Comparator.comparing(Trip::getPlannedStartTime, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(Trip::getId));
        Map<Long, User> users = new LinkedHashMap<>();
        Map<Long, List<Trip>> tripsByUser = new LinkedHashMap<>();
        for (Trip trip : trips) {
            for (User staff : audienceResolver.staffUsers(trip)) {
                users.putIfAbsent(staff.getId(), staff);
                tripsByUser.computeIfAbsent(staff.getId(), id -> new ArrayList<>()).add(trip);
            }
        }
        int inserted = 0;
        for (Map.Entry<Long, List<Trip>> entry : tripsByUser.entrySet()) {
            List<Trip> mine = entry.getValue();
            String lines = mine.stream()
                    .map(t -> TripLabels.time(t.getPlannedStartTime()) + " " + TripLabels.direction(t.getDirection())
                            + " — " + t.getRoute().getName())
                    .collect(Collectors.joining("; "));
            String body = TripLabels.date(date) + " için " + mine.size() + " seferiniz var: " + lines + ".";
            inserted += notificationService.notify(List.of(users.get(entry.getKey())), NotificationCategory.REMINDER,
                    "Yarınki seferleriniz", body, "staff-daily:" + entry.getKey() + ":" + date,
                    NotificationLinks.TRIPS);
        }
        log.info("Personel günlük hatırlatma: tarih={} sefer={} yeni bildirim={}", date, trips.size(), inserted);
        return inserted;
    }

    // ---------------------------------------------------------------- yönetici: geç başlama + GPS kaybı

    /** 5 dakikada bir: bugün planlanan kalkışından 15 dk sonra hâlâ PLANNED olan seferler → ADMIN'ler + personel. */
    @Scheduled(cron = "0 */5 * * * *", zone = "Europe/Istanbul")
    @Transactional
    public void checkLateStarts() {
        if (!cronEnabled) {
            return;
        }
        checkLateStarts(clock.instant());
    }

    @Transactional
    public int checkLateStarts(Instant now) {
        LocalDate today = LocalDate.ofInstant(now, ZONE);
        List<User> admins = audienceResolver.adminUsers();
        int inserted = 0;
        for (Trip trip : tripRepository.findByBusinessDateAndStatus(today, TripStatus.PLANNED)) {
            LocalTime planned = trip.getPlannedStartTime();
            if (planned == null) {
                continue;
            }
            Instant deadline = trip.getBusinessDate().atTime(planned).atZone(ZONE).toInstant().plus(LATE_START_GRACE);
            if (!now.isAfter(deadline)) {
                continue;
            }
            List<User> recipients = new ArrayList<>(admins);
            recipients.addAll(audienceResolver.staffUsers(trip));
            inserted += notificationService.notify(recipients, NotificationCategory.OPERATIONS, "Sefer başlamadı",
                    TripLabels.describe(trip) + " planlanan " + TripLabels.time(planned)
                            + " kalkışından 15 dakika sonra hâlâ başlatılmadı.",
                    "trip:" + trip.getId() + ":late-start", NotificationLinks.trip(trip.getId()));
        }
        return inserted;
    }

    /** 5 dakikada bir: IN_PROGRESS seferde 5 dk'dır konum yok → ADMIN'ler (sefer başına bir kez). */
    @Scheduled(cron = "30 */5 * * * *", zone = "Europe/Istanbul")
    @Transactional
    public void checkGpsLost() {
        if (!cronEnabled) {
            return;
        }
        checkGpsLost(clock.instant());
    }

    @Transactional
    public int checkGpsLost(Instant now) {
        Instant threshold = now.minus(GPS_LOST_AFTER);
        List<User> admins = null;
        int inserted = 0;
        for (Trip trip : tripRepository.findByStatus(TripStatus.IN_PROGRESS)) {
            Optional<VehicleLocation> last = vehicleLocationRepository.findFirstByTripIdOrderByRecordedAtDesc(trip.getId());
            boolean lost = last.isPresent()
                    ? last.get().getRecordedAt().isBefore(threshold)
                    : trip.getStartedAt() != null && trip.getStartedAt().isBefore(threshold);
            if (!lost) {
                continue;
            }
            if (admins == null) {
                admins = audienceResolver.adminUsers();
            }
            String body = last.isPresent()
                    ? TripLabels.describe(trip) + " devam ediyor ancak 5 dakikadır araç konumu gelmiyor."
                    : TripLabels.describe(trip) + " başlatıldı ancak henüz hiç araç konumu gelmedi.";
            inserted += notificationService.notify(admins, NotificationCategory.OPERATIONS, "Araç konumu alınamıyor",
                    body, "trip:" + trip.getId() + ":gps-lost", NotificationLinks.trip(trip.getId()));
        }
        return inserted;
    }
}
