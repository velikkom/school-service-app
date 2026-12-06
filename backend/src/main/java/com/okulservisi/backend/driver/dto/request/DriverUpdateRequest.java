package com.okulservisi.backend.driver.dto.request;

import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.Pattern;

/** Kısmi güncelleme (D-2): null alan değişmez. */
public record DriverUpdateRequest(
        @Size(max = 50, message = "Lisans numarası en fazla 50 karakter olabilir.")
        @Pattern(regexp = "(?s).*\\S.*", message = "Lisans numarası boş olamaz.") String licenseNo,
        Boolean isActive) {
}
