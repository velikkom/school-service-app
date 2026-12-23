package com.okulservisi.backend.serviceplan.dto.response;

import java.time.LocalDate;
import java.util.List;

/** §33 {@code POST /api/service-holidays}. */
public record ServiceHolidayCreateResponse(List<ServiceHolidayResponse> created, List<LocalDate> skippedDates) {
}
