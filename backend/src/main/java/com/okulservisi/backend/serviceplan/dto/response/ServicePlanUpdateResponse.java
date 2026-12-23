package com.okulservisi.backend.serviceplan.dto.response;

import java.util.List;

/** §33 {@code PATCH /api/service-plans/{id}}. */
public record ServicePlanUpdateResponse(
        ServicePlanResponse plan,
        int updatedTrips,
        int removedTrips,
        int createdTrips,
        List<SkippedPlanDay> skipped) {
}
