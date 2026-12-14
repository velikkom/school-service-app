package com.okulservisi.backend.route.dto.request;

import jakarta.validation.constraints.NotEmpty;
import java.util.List;

/** V20: {@code PUT /api/routes/{routeId}/stops/order} — güzergâhın TÜM duraklarının yeni sırası (1'den başlar). */
public record StopOrderRequest(@NotEmpty(message = "stopIds zorunludur.") List<Long> stopIds) {
}
