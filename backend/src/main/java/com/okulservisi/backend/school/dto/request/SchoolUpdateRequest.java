package com.okulservisi.backend.school.dto.request;

import com.okulservisi.backend.common.validation.ValidTrPhone;
/** Kısmi güncelleme (PATCH, ADMIN). {@code isActive} de bu endpoint üzerinden (ADMIN) değiştirilir —
 * docs/API.md bu modül için ayrı bir deactivate alt-endpoint'i tanımlamamıştır (Vehicle ile aynı). */
public record SchoolUpdateRequest(
        String name,
        String address,
        @ValidTrPhone String phone,
        Boolean isActive) {
}
