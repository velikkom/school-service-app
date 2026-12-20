package com.okulservisi.backend.route.dto.response;

import java.util.List;

/**
 * V24 (2026-12-20): {@code GET /api/assignments/suggestions} satırı — o yön+tarihte aktif ataması olmayan aktif
 * bir öğrenci ve önerisi. {@code best} {@code null} ise {@code note} gerekçeyi söyler; {@code alternatives} en çok 2.
 */
public record AssignmentSuggestionRow(
        Long studentId,
        String fullName,
        Long schoolId,
        String schoolName,
        String district,
        String neighborhood,
        boolean hasAddress,
        boolean hasLocation,
        AssignmentSuggestionOption best,
        List<AssignmentSuggestionOption> alternatives,
        String note) {
}
