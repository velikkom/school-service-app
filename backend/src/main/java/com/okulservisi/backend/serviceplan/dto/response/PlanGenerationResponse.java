package com.okulservisi.backend.serviceplan.dto.response;

import java.util.List;

/** §33 {@code POST /api/service-plans/generate}. */
public record PlanGenerationResponse(int created, List<SkippedPlanDay> skipped) {
}
