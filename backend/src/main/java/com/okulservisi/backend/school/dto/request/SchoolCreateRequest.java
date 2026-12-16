package com.okulservisi.backend.school.dto.request;

import com.okulservisi.backend.common.validation.ValidTrPhone;
import jakarta.validation.constraints.NotBlank;

/** docs/API.md §20: {@code name} zorunlu ve benzersizdir (büyük/küçük harf duyarsız). */
public record SchoolCreateRequest(
        @NotBlank(message = "Okul adı zorunludur.") String name,
        String address,
        @ValidTrPhone String phone) {
}
