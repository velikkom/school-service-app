package com.okulservisi.backend.serviceplan.controller;

import com.okulservisi.backend.security.annotation.AdminOnly;
import com.okulservisi.backend.serviceplan.dto.request.TripBulkCancelRequest;
import com.okulservisi.backend.serviceplan.dto.request.TripBulkUpdateRequest;
import com.okulservisi.backend.serviceplan.dto.response.TripBulkResponse;
import com.okulservisi.backend.serviceplan.service.TripBulkService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** docs/API.md §33 toplu günlük değişiklik / toplu iptal — yalnız ADMIN, kısmi başarı. */
@RestController
@RequestMapping("/api/trips")
@RequiredArgsConstructor
@AdminOnly
public class TripBulkController {

    private final TripBulkService bulkService;

    @PostMapping("/bulk-update")
    public TripBulkResponse bulkUpdate(@Valid @RequestBody TripBulkUpdateRequest request) {
        return bulkService.bulkUpdate(request);
    }

    @PostMapping("/bulk-cancel")
    public TripBulkResponse bulkCancel(@Valid @RequestBody TripBulkCancelRequest request) {
        return bulkService.bulkCancel(request);
    }
}
