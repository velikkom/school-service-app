package com.okulservisi.backend.parent.dto.request;

import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.Pattern;

/** Kısmi güncelleme (PATCH, ADMIN). {@code userId} buradan değiştirilemez. */
public record ParentUpdateRequest(
        @Size(max = 150, message = "Ad soyad en fazla 150 karakter olabilir.")
        @Pattern(regexp = "(?s).*\\S.*", message = "Ad soyad boş olamaz.") String fullName,
        @Size(max = 20, message = "Telefon en fazla 20 karakter olabilir.") String phone,
        @Pattern(regexp = "\\d{11}", message = "T.C. kimlik numarası 11 hane olmalıdır.") String tcNo) {
}
