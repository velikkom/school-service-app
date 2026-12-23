package com.okulservisi.backend.serviceplan.dto.response;

import java.time.LocalDate;

/** §33 üretimde / plan güncellemesinde atlanan gün. */
public record SkippedPlanDay(Long planId, String routeName, LocalDate date, String reason) {
}
