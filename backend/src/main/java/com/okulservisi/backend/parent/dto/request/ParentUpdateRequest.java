package com.okulservisi.backend.parent.dto.request;

import com.okulservisi.backend.common.validation.ValidTrPhone;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.Pattern;

/** Kısmi güncelleme (PATCH, ADMIN). {@code userId} buradan değiştirilemez. */
public record ParentUpdateRequest(
        @Size(max = 150, message = "Ad soyad en fazla 150 karakter olabilir.")
        @Pattern(regexp = "(?s).*\\S.*", message = "Ad soyad boş olamaz.") String fullName,
        @ValidTrPhone String phone,
        @Pattern(regexp = "\\d{11}", message = "T.C. kimlik numarası 11 hane olmalıdır.") String tcNo) {
}
