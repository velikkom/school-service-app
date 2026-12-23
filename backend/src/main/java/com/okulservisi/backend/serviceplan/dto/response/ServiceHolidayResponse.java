package com.okulservisi.backend.serviceplan.dto.response;

import java.time.LocalDate;

public record ServiceHolidayResponse(Long id, LocalDate date, String name) {
}
