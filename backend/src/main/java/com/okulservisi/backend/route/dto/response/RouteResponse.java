package com.okulservisi.backend.route.dto.response;

import com.okulservisi.backend.route.entity.RouteDirection;
import java.time.LocalTime;

/** {@code targetTime} (V22): Toplamada okula varış, Dağıtımda okuldan çıkış saati; {@code null} olabilir. */
public record RouteResponse(Long id, String name, RouteDirection direction, boolean isActive, LocalTime targetTime) {
}
