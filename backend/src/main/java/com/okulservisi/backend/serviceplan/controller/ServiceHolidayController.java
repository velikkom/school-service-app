package com.okulservisi.backend.serviceplan.controller;

import com.okulservisi.backend.security.annotation.AdminOnly;
import com.okulservisi.backend.serviceplan.dto.request.ServiceHolidayCreateRequest;
import com.okulservisi.backend.serviceplan.dto.response.ServiceHolidayCreateResponse;
import com.okulservisi.backend.serviceplan.dto.response.ServiceHolidayResponse;
import com.okulservisi.backend.serviceplan.entity.ServiceHoliday;
import com.okulservisi.backend.serviceplan.service.ServiceHolidayService;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** docs/API.md §33 tatil takvimi — yalnız ADMIN. */
@RestController
@RequestMapping("/api/service-holidays")
@RequiredArgsConstructor
@AdminOnly
public class ServiceHolidayController {

    private final ServiceHolidayService holidayService;

    @GetMapping
    public List<ServiceHolidayResponse> list(@RequestParam(required = false) Integer year) {
        return holidayService.list(year).stream().map(ServiceHolidayController::toResponse).toList();
    }

    @PostMapping
    public ResponseEntity<ServiceHolidayCreateResponse> create(@Valid @RequestBody ServiceHolidayCreateRequest request) {
        ServiceHolidayService.CreateResult result = holidayService.create(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(new ServiceHolidayCreateResponse(
                result.created().stream().map(ServiceHolidayController::toResponse).toList(), result.skippedDates()));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id) {
        holidayService.delete(id);
        return ResponseEntity.noContent().build();
    }

    private static ServiceHolidayResponse toResponse(ServiceHoliday holiday) {
        return new ServiceHolidayResponse(holiday.getId(), holiday.getDate(), holiday.getName());
    }
}
