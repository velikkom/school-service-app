package com.okulservisi.backend.route.controller;

import com.okulservisi.backend.auth.security.AuthenticatedUser;
import com.okulservisi.backend.route.api.RouteApiPaths;
import com.okulservisi.backend.route.dto.request.StopCreateRequest;
import com.okulservisi.backend.route.dto.request.StopOrderRequest;
import com.okulservisi.backend.route.dto.request.StopMergeRequest;
import com.okulservisi.backend.route.entity.Stop;
import org.springframework.web.bind.annotation.PutMapping;
import com.okulservisi.backend.route.dto.response.StopResponse;
import com.okulservisi.backend.route.dto.request.StopUpdateRequest;
import com.okulservisi.backend.route.mapper.StopMapper;
import com.okulservisi.backend.route.service.StopService;
import com.okulservisi.backend.security.annotation.AdminDriverOrHostess;
import com.okulservisi.backend.security.annotation.AdminOnly;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * docs/API.md "7. Güzergâh/Durak" — {@code /api/routes/{id}/stops}, create/update/delete ADMIN-only.
 * Class-level {@code @PreAuthorize} varsayılan ADMIN'dir; {@code list}/{@code getById} method
 * seviyesinde DRIVER/HOSTESS'i de kapsayacak şekilde genişletildi — {@code RouteController}'daki AYNI
 * desen (kendi atanmış güzergâhı salt-okunur görme, kapsam dışı 404).
 */
@RestController
@RequestMapping(RouteApiPaths.STOP_BASE)
@RequiredArgsConstructor
@AdminOnly
public class StopController {

    private final StopService stopService;
    private final StopMapper stopMapper;

    @GetMapping
    @AdminDriverOrHostess
    public List<StopResponse> list(@PathVariable Long routeId, @AuthenticationPrincipal AuthenticatedUser principal) {
        List<com.okulservisi.backend.route.entity.Stop> stops = stopService.listByRoute(routeId, principal);
        var students = stopService.activeStudentsByStop(routeId);
        return stops.stream().map(s -> stopMapper.toResponse(s, students.getOrDefault(s.getId(), List.of()))).toList();
    }

    /** V20: durakların yeni sırası (ADMIN). */
    /** V22: {@code POST /api/routes/{routeId}/stops/merge} — durakları tek ortak durakta birleştirir. */
    @PostMapping(RouteApiPaths.STOP_MERGE)
    @AdminOnly
    public StopResponse merge(@PathVariable Long routeId, @Valid @RequestBody StopMergeRequest request) {
        Stop merged = stopService.merge(routeId, request);
        var students = stopService.activeStudentsByStop(routeId);
        return stopMapper.toResponse(merged, students.getOrDefault(merged.getId(), List.of()));
    }

    @PutMapping(RouteApiPaths.STOP_ORDER)
    public List<StopResponse> reorder(@PathVariable Long routeId, @Valid @RequestBody StopOrderRequest request) {
        var students = stopService.activeStudentsByStop(routeId);
        return stopService.reorder(routeId, request.stopIds()).stream()
                .map(s -> stopMapper.toResponse(s, students.getOrDefault(s.getId(), List.of()))).toList();
    }

    @GetMapping(RouteApiPaths.STOP_BY_ID)
    @AdminDriverOrHostess
    public ResponseEntity<StopResponse> getById(@PathVariable Long routeId, @PathVariable Long stopId,
            @AuthenticationPrincipal AuthenticatedUser principal) {
        return ResponseEntity.ok(stopMapper.toResponse(stopService.getByIdAndRoute(routeId, stopId, principal)));
    }

    @PostMapping
    public ResponseEntity<StopResponse> create(@PathVariable Long routeId, @Valid @RequestBody StopCreateRequest request) {
        return ResponseEntity.ok(stopMapper.toResponse(stopService.create(routeId, request)));
    }

    @PatchMapping(RouteApiPaths.STOP_BY_ID)
    public ResponseEntity<StopResponse> update(@PathVariable Long routeId, @PathVariable Long stopId,
            @Valid @RequestBody StopUpdateRequest request) {
        return ResponseEntity.ok(stopMapper.toResponse(stopService.update(routeId, stopId, request)));
    }

    @DeleteMapping(RouteApiPaths.STOP_BY_ID)
    public ResponseEntity<Void> delete(@PathVariable Long routeId, @PathVariable Long stopId) {
        stopService.delete(routeId, stopId);
        return ResponseEntity.noContent().build();
    }
}
