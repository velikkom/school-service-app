package com.okulservisi.backend.route.dto.response;

import java.util.List;

/** Toplu işlem sonucu: işlenen öğrenciler ve gerekçesiyle atlananlar (işlem kısmi başarılı olabilir). */
public record AssignmentBulkResponse(List<Long> doneStudentIds, List<Skipped> skipped) {

    public record Skipped(Long studentId, String fullName, String reason) {
    }
}
