package com.okulservisi.backend.serviceplan.dto.response;

import java.util.List;

/** §33 toplu değişiklik / toplu iptal: kısmi başarı. */
public record TripBulkResponse(List<Long> doneTripIds, List<Skipped> skipped) {

    public record Skipped(Long tripId, String reason) {
    }
}
