package com.okulservisi.backend.route.service;

import com.okulservisi.backend.common.exception.BadRequestException;
import com.okulservisi.backend.route.entity.Route;
import com.okulservisi.backend.route.entity.RouteDirection;
import com.okulservisi.backend.route.entity.Stop;
import com.okulservisi.backend.route.entity.StopKind;
import com.okulservisi.backend.route.entity.StudentRouteAssignment;
import com.okulservisi.backend.route.repository.StopChangeRequestRepository;
import com.okulservisi.backend.route.repository.StopRepository;
import com.okulservisi.backend.route.repository.StudentRouteAssignmentRepository;
import com.okulservisi.backend.student.entity.Student;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * V20 (2026-12-13): öğrencinin evi kendi durağıdır. Bir öğrenci güzergâha atanınca adresinden bir
 * {@link StopKind#HOME} durağı bulunur ya da oluşturulur; aynı adresteki kardeşler aynı durağı paylaşır.
 * Yeni ev durağı güzergâhın sonuna eklenir, saati son durak + 5 dk olarak önerilir; yönetici sırayı ve
 * saati sonradan düzenler. Hiçbir atamanın/talebin göstermediği ev durağı silinir.
 */
@Service
@RequiredArgsConstructor
public class HomeStopService {

    private static final ZoneId ZONE = ZoneId.of("Europe/Istanbul");
    private static final Locale TR = Locale.forLanguageTag("tr-TR");
    private static final int GAP_MINUTES = 5;
    private static final int NAME_MAX = 150;
    private static final int ADDRESS_MAX = 500;

    private final StopRepository stopRepository;
    private final StudentRouteAssignmentRepository assignmentRepository;
    private final StopChangeRequestRepository stopChangeRequestRepository;
    private final StopSequencer stopSequencer;

    /** Öğrencinin adresine ait ev durağını bu güzergâhta bulur, yoksa sona ekler. Adres yoksa 400. */
    @Transactional
    public Stop resolveHomeStop(Route route, Student student) {
        if (!hasAddress(student)) {
            throw new BadRequestException(student.getFullName()
                    + " için kayıtlı adres yok. Ev durağı oluşturulabilmesi için önce öğrencinin adresini girin.");
        }
        String key = addressKey(student);
        return stopRepository.findByRouteIdAndKindAndAddressKey(route.getId(), StopKind.HOME, key)
                .orElseGet(() -> createHomeStop(route, student, key));
    }

    private Stop createHomeStop(Route route, Student student, String key) {
        Stop last = stopRepository.findFirstByRouteIdOrderBySequenceNoDesc(route.getId()).orElse(null);
        Stop stop = new Stop();
        stop.setRoute(route);
        stop.setKind(StopKind.HOME);
        stop.setAddressKey(key);
        stop.setAddressText(truncate(fullAddress(student), ADDRESS_MAX));
        stop.setName(truncate(shortName(student), NAME_MAX));
        stop.setSequenceNo(last == null ? 1 : last.getSequenceNo() + 1);
        stop.setPlannedTime(suggestTime(route, last));
        if (student.hasLocation()) {
            // V24: öğrencinin ev konumu durağın haritadaki yeri olur.
            stop.setLatitude(student.getLatitude());
            stop.setLongitude(student.getLongitude());
        }
        return stopRepository.saveAndFlush(stop);
    }

    /**
     * V24: öğrencinin adresine ait (tüm güzergâhlardaki) konumsuz ev duraklarına öğrencinin konumunu yazar.
     * Konumu olan (elle girilmiş ya da daha önce kopyalanmış) duraklara dokunulmaz. Döner: güncellenen durak sayısı.
     */
    @Transactional
    public int copyLocationToHomeStops(Student student) {
        if (!student.hasLocation() || !hasAddress(student)) {
            return 0;
        }
        List<Stop> stops = stopRepository.findByKindAndAddressKeyAndLatitudeIsNull(StopKind.HOME, addressKey(student));
        for (Stop stop : stops) {
            stop.setLatitude(student.getLatitude());
            stop.setLongitude(student.getLongitude());
        }
        stopRepository.saveAllAndFlush(stops);
        return stops.size();
    }

    /**
     * Adresi değişen öğrencinin bugün ve sonrasında geçerli ev durağı atamalarını yeni adresin durağına
     * taşır; eski durak boşaldıysa silinir. Döner: durağı değişen atamalar.
     */
    @Transactional
    public List<StudentRouteAssignment> relocate(Student student) {
        List<StudentRouteAssignment> moved = new ArrayList<>();
        if (!hasAddress(student)) {
            return moved;
        }
        LocalDate today = LocalDate.now(ZONE);
        for (StudentRouteAssignment assignment : assignmentRepository.findCurrentHomeAssignmentsOfStudent(student.getId(), today)) {
            Stop previous = assignment.getStop();
            Stop target = resolveHomeStop(assignment.getRoute(), student);
            if (target.getId().equals(previous.getId())) {
                continue;
            }
            assignment.setStop(target);
            assignmentRepository.saveAndFlush(assignment);
            releaseIfOrphan(previous);
            moved.add(assignment);
        }
        return moved;
    }

    /** Ev durağına artık hiçbir atama ya da durak değişikliği talebi bağlı değilse siler. */
    @Transactional
    public void releaseIfOrphan(Stop stop) {
        if (stop == null || stop.getKind() != StopKind.HOME) {
            return;
        }
        if (assignmentRepository.existsByStopId(stop.getId())
                || stopChangeRequestRepository.existsByRequestedStopId(stop.getId())) {
            return;
        }
        Long routeId = stop.getRoute().getId();
        stopRepository.delete(stop);
        stopRepository.flush();
        stopSequencer.compact(routeId);
    }

    public static boolean hasAddress(Student student) {
        return student.getAddressLine() != null && !student.getAddressLine().isBlank();
    }

    /** Normalize edilmiş (küçük harf, tek boşluk) il|ilçe|mahalle|adres satırının SHA-256 özeti. */
    public static String addressKey(Student student) {
        String normalized = Stream.of(student.getCity(), student.getDistrict(), student.getNeighborhood(),
                        student.getAddressLine())
                .map(HomeStopService::normalize)
                .collect(Collectors.joining("|"));
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(normalized.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 kullanılamıyor.", e);
        }
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim().replaceAll("\\s+", " ").toLowerCase(TR);
    }

    private static String shortName(Student student) {
        String neighborhood = clean(student.getNeighborhood());
        String line = clean(student.getAddressLine());
        return neighborhood == null ? line : neighborhood + " – " + line;
    }

    private static String fullAddress(Student student) {
        String region = Stream.of(student.getDistrict(), student.getCity())
                .map(HomeStopService::clean).filter(Objects::nonNull).collect(Collectors.joining("/"));
        return Stream.of(student.getAddressLine(), student.getNeighborhood(), region.isEmpty() ? null : region)
                .map(HomeStopService::clean).filter(Objects::nonNull).collect(Collectors.joining(", "));
    }

    private static String clean(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim().replaceAll("\\s+", " ");
    }

    private static LocalTime suggestTime(Route route, Stop last) {
        if (last == null) {
            return route.getDirection() == RouteDirection.MORNING ? LocalTime.of(7, 0) : LocalTime.of(16, 0);
        }
        LocalTime next = last.getPlannedTime().plusMinutes(GAP_MINUTES);
        return next.isBefore(last.getPlannedTime()) ? LocalTime.of(23, 59) : next;
    }

    private static String truncate(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max);
    }
}
