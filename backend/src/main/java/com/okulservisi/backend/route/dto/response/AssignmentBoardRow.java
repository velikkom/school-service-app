package com.okulservisi.backend.route.dto.response;

import java.time.LocalDate;

/**
 * 2026-12-14: {@code GET /api/assignments/board} satırı — aktif bir öğrenci, adresi ve verilen yön+tarihteki
 * güncel ataması (yoksa atama alanları {@code null}).
 */
public record AssignmentBoardRow(
        Long studentId,
        String fullName,
        String schoolName,
        String grade,
        String city,
        String district,
        String neighborhood,
        String addressLine,
        boolean hasAddress,
        /* V24: öğrencinin ev konumu girilmiş mi. */
        boolean hasLocation,
        Long assignmentId,
        Long routeId,
        String routeName,
        Long stopId,
        String stopName,
        LocalDate validFrom,
        LocalDate validTo) {
}
