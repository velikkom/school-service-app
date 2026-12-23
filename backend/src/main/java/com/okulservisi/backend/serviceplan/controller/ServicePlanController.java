package com.okulservisi.backend.serviceplan.controller;

import com.okulservisi.backend.security.annotation.AdminOnly;
import com.okulservisi.backend.serviceplan.dto.request.PlanTripCreateRequest;
import com.okulservisi.backend.serviceplan.dto.request.ServicePlanCreateRequest;
import com.okulservisi.backend.serviceplan.dto.request.ServicePlanUpdateRequest;
import com.okulservisi.backend.serviceplan.dto.response.PlanGenerationResponse;
import com.okulservisi.backend.serviceplan.dto.response.ServicePlanCalendarResponse;
import com.okulservisi.backend.serviceplan.dto.response.ServicePlanResponse;
import com.okulservisi.backend.serviceplan.dto.response.ServicePlanUpdateResponse;
import com.okulservisi.backend.serviceplan.mapper.ServicePlanMapper;
import com.okulservisi.backend.serviceplan.service.ServicePlanCalendarService;
import com.okulservisi.backend.serviceplan.service.ServicePlanGenerator;
import com.okulservisi.backend.serviceplan.service.ServicePlanService;
import com.okulservisi.backend.trip.dto.response.TripResponse;
import com.okulservisi.backend.trip.mapper.TripMapper;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** docs/API.md §33 servis planı — yalnız ADMIN. */
@RestController
@RequestMapping("/api/service-plans")
@RequiredArgsConstructor
@AdminOnly
public class ServicePlanController {

    private final ServicePlanService planService;
    private final ServicePlanGenerator generator;
    private final ServicePlanCalendarService calendarService;
    private final ServicePlanMapper planMapper;
    private final TripMapper tripMapper;

    @GetMapping
    public List<ServicePlanResponse> list(@RequestParam(required = false) Long routeId,
            @RequestParam(required = false) LocalDate activeOn) {
        return planService.list(routeId, activeOn).stream().map(planMapper::toResponse).toList();
    }

    @GetMapping("/calendar")
    public ServicePlanCalendarResponse calendar(@RequestParam String month) {
        YearMonth parsed;
        try {
            parsed = YearMonth.parse(month);
        } catch (DateTimeParseException ex) {
            throw new com.okulservisi.backend.common.exception.BadRequestException("month YYYY-MM biçiminde olmalıdır.");
        }
        return calendarService.calendar(parsed);
    }

    @GetMapping("/{id}")
    public ServicePlanResponse get(@PathVariable Long id) {
        return planMapper.toResponse(planService.get(id));
    }

    @PostMapping
    public ResponseEntity<ServicePlanResponse> create(@Valid @RequestBody ServicePlanCreateRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(planMapper.toResponse(planService.create(request)));
    }

    @PatchMapping("/{id}")
    public ServicePlanUpdateResponse update(@PathVariable Long id, @Valid @RequestBody ServicePlanUpdateRequest request) {
        ServicePlanService.UpdateResult result = planService.update(id, request);
        return new ServicePlanUpdateResponse(planMapper.toResponse(result.plan()), result.updatedTrips(),
                result.removedTrips(), result.createdTrips(), result.skipped());
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id) {
        planService.delete(id);
        return ResponseEntity.noContent().build();
    }

    /** "Şimdi oluştur": tüm planlar için ufku doldurur. */
    @PostMapping("/generate")
    public PlanGenerationResponse generate() {
        ServicePlanGenerator.Result result = generator.run(generator.today());
        return new PlanGenerationResponse(result.created(), result.skipped());
    }

    @PostMapping("/{id}/trips")
    public ResponseEntity<TripResponse> createTrip(@PathVariable Long id,
            @Valid @RequestBody PlanTripCreateRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(tripMapper.toResponse(planService.createTripForDay(id, request.date())));
    }
}
