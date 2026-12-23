package com.okulservisi.backend.serviceplan.service;

import com.okulservisi.backend.common.exception.ApiException;
import com.okulservisi.backend.common.exception.BadRequestException;
import com.okulservisi.backend.notification.entity.NotificationCategory;
import com.okulservisi.backend.notification.service.OperationalNotificationService;
import com.okulservisi.backend.serviceplan.dto.request.TripBulkCancelRequest;
import com.okulservisi.backend.serviceplan.dto.request.TripBulkUpdateRequest;
import com.okulservisi.backend.serviceplan.dto.response.TripBulkResponse;
import com.okulservisi.backend.trip.dto.request.TripUpdateRequest;
import com.okulservisi.backend.trip.entity.Trip;
import com.okulservisi.backend.trip.policy.TripAudienceResolver;
import com.okulservisi.backend.trip.service.TripLabels;
import com.okulservisi.backend.trip.service.TripService;
import com.okulservisi.backend.trip.service.TripUpdateOutcome;
import com.okulservisi.backend.user.entity.User;
import com.okulservisi.backend.user.repository.UserRepository;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Function;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * docs/API.md §33 "Günlük değişiklik — toplu". Her sefer KENDİ (SERIALIZABLE) transaction'ında §21 PATCH / §9 iptal
 * kurallarıyla işlenir; biri başarısız olursa diğerleri geri alınmaz (kısmi başarı). Sefer başına §21 bildirimleri
 * yazılmaz; işlem sonunda etkilenen her yolcu/veli/personele istek başı TEK özet gider
 * ({@code trip-bulk:{requestId}:{userId}}, {@code requestId} rastgele UUID).
 *
 * <p>Not: özet bildirim ayrı (son) transaction'da yazılır; sefer değişiklikleri o ana kadar commit edilmiştir.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TripBulkService {

    private final TripService tripService;
    private final TripAudienceResolver audienceResolver;
    private final OperationalNotificationService notificationService;
    private final UserRepository userRepository;
    private final PlatformTransactionManager transactionManager;

    /** Bir kullanıcının özetindeki bir satır: "{güzergâh}: {günler} günleri {değişiklik}". */
    private record Line(String routeLabel, String change) {
    }

    /** userId → (satır → tarihler). */
    private static final class Digest {
        final Map<Long, Map<Line, Set<LocalDate>>> byUser = new LinkedHashMap<>();

        void add(Iterable<User> users, Line line, LocalDate date) {
            for (User user : users) {
                if (user != null) {
                    byUser.computeIfAbsent(user.getId(), k -> new LinkedHashMap<>())
                            .computeIfAbsent(line, k -> new TreeSet<>()).add(date);
                }
            }
        }
    }

    public TripBulkResponse bulkUpdate(TripBulkUpdateRequest request) {
        boolean removeHostess = Boolean.TRUE.equals(request.removeHostess());
        if (removeHostess && request.hostessId() != null) {
            throw new BadRequestException("hostessId ve removeHostess birlikte gönderilemez.");
        }
        if (request.vehicleId() == null && request.driverId() == null && request.hostessId() == null && !removeHostess
                && request.plannedStartTime() == null) {
            throw new BadRequestException("En az bir değişiklik alanı gönderilmelidir.");
        }
        TripUpdateRequest update = new TripUpdateRequest(request.plannedStartTime(), request.vehicleId(),
                request.driverId(), request.hostessId(), removeHostess ? Boolean.TRUE : null);
        Digest digest = new Digest();
        TripBulkResponse response = forEach(request.tripIds(), id -> {
            TripUpdateOutcome outcome = tripService.updateWithoutNotifications(id, update);
            if (outcome.anyChange()) {
                Trip trip = outcome.trip();
                Line line = new Line(ServicePlanLabels.route(trip.getRoute()), changeText(outcome));
                List<User> users = new ArrayList<>(audienceResolver.familyUsers(trip));
                users.addAll(audienceResolver.staffUsers(trip));
                users.add(outcome.previousDriverUser());
                users.add(outcome.previousHostessUser());
                digest.add(users, line, trip.getBusinessDate());
            }
        });
        sendDigest(digest, "Toplu servis değişikliği", " günleri ");
        return response;
    }

    public TripBulkResponse bulkCancel(TripBulkCancelRequest request) {
        String reason = request.reason() == null || request.reason().isBlank() ? null : request.reason().trim();
        Digest digest = new Digest();
        TripBulkResponse response = forEach(request.tripIds(), id -> {
            Trip trip = tripService.cancelWithoutNotifications(id, reason);
            Line line = new Line(ServicePlanLabels.route(trip.getRoute()),
                    "seferleri iptal edildi" + (reason == null ? "" : " (Gerekçe: " + reason + ")"));
            List<User> users = new ArrayList<>(audienceResolver.familyUsers(trip));
            users.addAll(audienceResolver.staffUsers(trip));
            digest.add(users, line, trip.getBusinessDate());
        });
        sendDigest(digest, "Seferler iptal edildi", " ");
        return response;
    }

    private interface TripAction {
        void apply(Long tripId);
    }

    private TripBulkResponse forEach(List<Long> tripIds, TripAction action) {
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_SERIALIZABLE);
        List<Long> done = new ArrayList<>();
        List<TripBulkResponse.Skipped> skipped = new ArrayList<>();
        for (Long id : new LinkedHashSet<>(tripIds)) {
            if (id == null) {
                continue;
            }
            try {
                tx.executeWithoutResult(status -> action.apply(id));
                done.add(id);
            } catch (ApiException ex) {
                skipped.add(new TripBulkResponse.Skipped(id, ex.getMessage()));
            } catch (ConcurrencyFailureException ex) {
                skipped.add(new TripBulkResponse.Skipped(id,
                        "Bu sefer şu anda başka bir istekle çakıştı, lütfen tekrar deneyin."));
            } catch (DataIntegrityViolationException ex) {
                log.warn("Toplu sefer işleminde veri bütünlüğü ihlali: tripId={}", id);
                skipped.add(new TripBulkResponse.Skipped(id, "İşlem veri bütünlüğü kuralını ihlal ediyor."));
            }
        }
        return new TripBulkResponse(done, skipped);
    }

    private void sendDigest(Digest digest, String title, String joiner) {
        if (digest.byUser.isEmpty()) {
            return;
        }
        String requestId = UUID.randomUUID().toString();
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        tx.executeWithoutResult(status -> {
            Map<Long, User> users = new LinkedHashMap<>();
            userRepository.findAllById(digest.byUser.keySet()).forEach(u -> users.put(u.getId(), u));
            Function<User, String> links = ServicePlanLabels.links();
            digest.byUser.forEach((userId, lines) -> {
                User user = users.get(userId);
                if (user == null) {
                    return;
                }
                List<String> sentences = new ArrayList<>();
                lines.forEach((line, dates) -> sentences.add(
                        line.routeLabel() + ": " + ServicePlanLabels.days(dates) + joiner + line.change() + "."));
                notificationService.notify(List.of(user), NotificationCategory.OPERATIONS, title,
                        String.join(" ", sentences), "trip-bulk:" + requestId + ":" + userId, links);
            });
        });
    }

    private static String changeText(TripUpdateOutcome outcome) {
        Trip trip = outcome.trip();
        List<String> parts = new ArrayList<>();
        if (outcome.vehicleChanged()) {
            parts.add("araç " + trip.getVehicle().getPlate());
        }
        if (outcome.driverChanged()) {
            parts.add("şoför " + trip.getDriver().getUser().getFullName());
        }
        if (outcome.hostessChanged()) {
            parts.add(trip.getHostess() == null ? "hostes yok" : "hostes " + trip.getHostess().getUser().getFullName());
        }
        if (outcome.timeChanged()) {
            parts.add("kalkış " + TripLabels.time(trip.getPlannedStartTime()));
        }
        return String.join(", ", parts);
    }
}
