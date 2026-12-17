package com.okulservisi.backend.route.dto.response;

import com.okulservisi.backend.route.entity.RouteDirection;
import java.time.LocalTime;

/** {@code targetTime} (V22): Toplamada okula varış, Dağıtımda okuldan çıkış saati; {@code null} olabilir.
 * V23: güzergâhın okulu — {@code schoolId}, {@code schoolName}, {@code schoolLatitude}, {@code schoolLongitude}
 * (okul yoksa / konumu yoksa {@code null}; koordinatlar Double, global BigDecimal serileştiricisi 2 hane biçimler). */
public record RouteResponse(Long id, String name, RouteDirection direction, boolean isActive, LocalTime targetTime,
        Long schoolId, String schoolName, Double schoolLatitude, Double schoolLongitude) {
}
