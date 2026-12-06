package com.okulservisi.backend.route.dto.request;

import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import java.time.LocalTime;

public record StopUpdateRequest(
        @Size(max = 150, message = "Ad en fazla 150 karakter olabilir.")
        @Pattern(regexp = "(?s).*\\S.*", message = "Ad boş olamaz.") String name,
        @Positive(message = "sequenceNo pozitif olmalıdır.") Integer sequenceNo,
        LocalTime plannedTime) {
}
