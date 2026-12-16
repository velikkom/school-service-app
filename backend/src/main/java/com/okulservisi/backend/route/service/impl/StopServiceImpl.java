package com.okulservisi.backend.route.service.impl;

import com.okulservisi.backend.auth.security.AuthenticatedUser;
import com.okulservisi.backend.common.exception.ConflictException;
import com.okulservisi.backend.common.exception.NotFoundException;
import com.okulservisi.backend.route.dto.request.StopCreateRequest;
import com.okulservisi.backend.route.dto.request.StopUpdateRequest;
import com.okulservisi.backend.route.entity.Route;
import com.okulservisi.backend.route.entity.Stop;
import com.okulservisi.backend.route.repository.RouteRepository;
import com.okulservisi.backend.route.repository.StopChangeRequestRepository;
import com.okulservisi.backend.route.repository.StopRepository;
import com.okulservisi.backend.route.dto.request.StopMergeRequest;
import java.math.BigDecimal;
import com.okulservisi.backend.route.repository.StudentRouteAssignmentRepository;
import com.okulservisi.backend.route.service.RouteService;
import com.okulservisi.backend.route.service.StopService;
import com.okulservisi.backend.common.exception.BadRequestException;
import com.okulservisi.backend.route.dto.response.StopResponse.StopStudentResponse;
import com.okulservisi.backend.route.entity.StopKind;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * docs/API.md "7. Güzergâh/Durak" — Stop create/update/delete ADMIN-only, {@code sequenceNo} route
 * içinde benzersiz/sıralı (docs/DATABASE_DESIGN.md UNIQUE(route_id, sequence_no)). {@code list}/
 * {@code getByIdAndRoute} (principal'lı overload) DRIVER/HOSTESS'e de açık — erişim kontrolü
 * {@link RouteService#getByIdForPrincipal} ÜZERİNDEN devredilir.
 */
@Service
@RequiredArgsConstructor
public class StopServiceImpl implements StopService {

    private final StopRepository stopRepository;
    private final RouteRepository routeRepository;
    private final RouteService routeService;
    private final StudentRouteAssignmentRepository studentRouteAssignmentRepository;
    private final StopChangeRequestRepository stopChangeRequestRepository;

    @Override
    public List<Stop> listByRoute(Long routeId) {
        assertRouteExists(routeId);
        return stopRepository.findByRouteIdOrderBySequenceNoAsc(routeId);
    }

    @Override
    public List<Stop> listByRoute(Long routeId, AuthenticatedUser principal) {
        routeService.getByIdForPrincipal(routeId, principal);
        return stopRepository.findByRouteIdOrderBySequenceNoAsc(routeId);
    }

    @Override
    public Stop getByIdAndRoute(Long routeId, Long stopId) {
        assertRouteExists(routeId);
        return stopRepository.findByIdAndRouteId(stopId, routeId)
                .orElseThrow(() -> NotFoundException.of("Durak", stopId));
    }

    @Override
    public Stop getByIdAndRoute(Long routeId, Long stopId, AuthenticatedUser principal) {
        routeService.getByIdForPrincipal(routeId, principal);
        return stopRepository.findByIdAndRouteId(stopId, routeId)
                .orElseThrow(() -> NotFoundException.of("Durak", stopId));
    }

    @Override
    @Transactional
    public Stop create(Long routeId, StopCreateRequest request) {
        Route route = routeRepository.findById(routeId).orElseThrow(() -> NotFoundException.of("Güzergâh", routeId));
        if (stopRepository.existsByRouteIdAndSequenceNo(routeId, request.sequenceNo())) {
            throw new ConflictException("Bu güzergâhta bu sıra numarası (sequenceNo) zaten kullanılıyor.");
        }
        Stop stop = new Stop();
        stop.setRoute(route);
        stop.setName(request.name());
        stop.setSequenceNo(request.sequenceNo());
        stop.setPlannedTime(request.plannedTime());
        applyLocation(stop, request.latitude(), request.longitude(), false);
        stop.setNote(blankToNull(request.note()));
        stop.setKind(StopKind.MANUAL);
        return stopRepository.save(stop);
    }

    @Override
    @Transactional
    public Stop update(Long routeId, Long stopId, StopUpdateRequest request) {
        Stop stop = getByIdAndRoute(routeId, stopId);
        if (request.sequenceNo() != null && !request.sequenceNo().equals(stop.getSequenceNo())
                && stopRepository.existsByRouteIdAndSequenceNo(routeId, request.sequenceNo())) {
            throw new ConflictException("Bu güzergâhta bu sıra numarası (sequenceNo) zaten kullanılıyor.");
        }
        if (request.name() != null) {
            stop.setName(request.name());
        }
        if (request.sequenceNo() != null) {
            stop.setSequenceNo(request.sequenceNo());
        }
        applyLocation(stop, request.latitude(), request.longitude(), Boolean.TRUE.equals(request.clearLocation()));
        if (request.note() != null) {
            stop.setNote(blankToNull(request.note()));
        }
        if (request.plannedTime() != null) {
            stop.setPlannedTime(request.plannedTime());
        }
        return stopRepository.save(stop);
    }

    @Override
    @Transactional
    public void delete(Long routeId, Long stopId) {
        Stop stop = getByIdAndRoute(routeId, stopId);
        if (studentRouteAssignmentRepository.existsByStopId(stop.getId())) {
            throw new ConflictException("Bu durağa bağlı öğrenci atamaları olduğu için silinemez.");
        }
        stopRepository.delete(stop);
    }

    @Override
    @Transactional
    public List<Stop> reorder(Long routeId, List<Long> stopIds) {
        assertRouteExists(routeId);
        List<Stop> stops = stopRepository.findByRouteIdOrderBySequenceNoAsc(routeId);
        if (stopIds.size() != stops.size() || !new HashSet<>(stopIds).equals(
                stops.stream().map(Stop::getId).collect(java.util.stream.Collectors.toSet()))) {
            throw new BadRequestException("stopIds güzergâhın tüm duraklarını tam olarak bir kez içermelidir.");
        }
        Map<Long, Stop> byId = new LinkedHashMap<>();
        stops.forEach(s -> byId.put(s.getId(), s));
        // UNIQUE(route_id, sequence_no) ertelenebilir değil: önce geçici negatif numaralar, sonra 1..n.
        for (int i = 0; i < stopIds.size(); i++) {
            byId.get(stopIds.get(i)).setSequenceNo(-(i + 1));
        }
        stopRepository.saveAllAndFlush(stops);
        for (int i = 0; i < stopIds.size(); i++) {
            byId.get(stopIds.get(i)).setSequenceNo(i + 1);
        }
        stopRepository.saveAllAndFlush(stops);
        return stopRepository.findByRouteIdOrderBySequenceNoAsc(routeId);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, List<StopStudentResponse>> activeStudentsByStop(Long routeId) {
        Map<Long, List<StopStudentResponse>> result = new LinkedHashMap<>();
        studentRouteAssignmentRepository.findActiveByRouteOnDate(routeId, LocalDate.now(ZoneId.of("Europe/Istanbul")))
                .forEach(a -> result.computeIfAbsent(a.getStop().getId(), k -> new ArrayList<>())
                        .add(new StopStudentResponse(a.getStudent().getId(), a.getStudent().getFullName())));
        return result;
    }

    private void assertRouteExists(Long routeId) {
        if (!routeRepository.existsById(routeId)) {
            throw NotFoundException.of("Güzergâh", routeId);
        }
    }

    @Override
    @Transactional
    public Stop merge(Long routeId, StopMergeRequest request) {
        assertRouteExists(routeId);
        java.util.LinkedHashSet<Long> ids = new java.util.LinkedHashSet<>(request.stopIds());
        if (ids.size() < 2 || ids.contains(null)) {
            throw new BadRequestException("En az iki farklı durak seçin.");
        }
        List<Stop> stops = new ArrayList<>();
        for (Long id : ids) {
            stops.add(getByIdAndRoute(routeId, id));
        }
        Stop target = stops.get(0);
        BigDecimal lat = request.latitude();
        BigDecimal lng = request.longitude();
        if ((lat == null) != (lng == null)) {
            throw new BadRequestException("Enlem ve boylam birlikte gönderilmelidir.");
        }
        if (lat == null) {
            Stop located = stops.stream().filter(s -> s.getLatitude() != null).findFirst().orElse(null);
            if (located != null) {
                lat = located.getLatitude();
                lng = located.getLongitude();
            }
        }
        List<Stop> others = stops.subList(1, stops.size());
        List<Long> otherIds = others.stream().map(Stop::getId).toList();
        studentRouteAssignmentRepository.moveToStop(otherIds, target);
        target.setKind(StopKind.MANUAL);
        target.setAddressKey(null);
        target.setAddressText(null);
        target.setName(request.name().trim());
        target.setNote(blankToNull(request.note()));
        target.setLatitude(lat);
        target.setLongitude(lng);
        stopRepository.saveAndFlush(target);
        for (Stop other : others) {
            // Veli durak değişikliği talebinde seçilmiş durak silinmez (geçmiş kayıt); boş kalır.
            if (!stopChangeRequestRepository.existsByRequestedStopId(other.getId())) {
                stopRepository.delete(other);
            }
        }
        stopRepository.flush();
        return target;
    }

    private static void applyLocation(Stop stop, BigDecimal lat, BigDecimal lng, boolean clear) {
        if (clear) {
            if (lat != null || lng != null) {
                throw new BadRequestException("clearLocation ile enlem/boylam birlikte gönderilemez.");
            }
            stop.setLatitude(null);
            stop.setLongitude(null);
            return;
        }
        if ((lat == null) != (lng == null)) {
            throw new BadRequestException("Enlem ve boylam birlikte gönderilmelidir.");
        }
        if (lat != null) {
            stop.setLatitude(lat);
            stop.setLongitude(lng);
        }
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
