package com.okulservisi.backend.serviceplan.dto.request;

import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;

/** docs/API.md §33 {@code POST /api/service-plans/{id}/trips}. */
public record PlanTripCreateRequest(@NotNull(message = "date zorunludur.") LocalDate date) {
}
