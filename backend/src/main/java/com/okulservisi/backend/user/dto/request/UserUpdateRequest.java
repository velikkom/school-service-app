package com.okulservisi.backend.user.dto.request;

import com.okulservisi.backend.common.validation.ValidTrPhone;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.Pattern;
import com.okulservisi.backend.user.entity.Role;

/**
 * Alanların tümü opsiyoneldir (kısmi güncelleme — PATCH). {@code role}/{@code isActive} sadece bu
 * endpoint'ten (ADMIN) değiştirilebilir; docs/RBAC_MATRIX.md kural 3.
 */
/** Kısmi güncelleme: null alan değişmez; gönderilen alan boş/aşırı uzun olamaz (güvenlik denetimi D-2). */
public record UserUpdateRequest(
        @Size(max = 150, message = "Ad soyad en fazla 150 karakter olabilir.")
        @Pattern(regexp = "(?s).*\\S.*", message = "Ad soyad boş olamaz.") String fullName,
        @ValidTrPhone String phone,
        Role role,
        Boolean isActive) {
}
