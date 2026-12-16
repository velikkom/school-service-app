package com.okulservisi.backend.user.dto.request;

import com.okulservisi.backend.common.validation.ValidTrPhone;
import com.okulservisi.backend.user.entity.Role;
import jakarta.validation.constraints.Email;
import com.okulservisi.backend.common.validation.ValidPassword;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * docs/API.md: "role zorunlu, sunucu geçici şifre üretir veya ADMIN belirler, passwordHash
 * istemciden alınmaz". {@code password} boş bırakılırsa sunucu rastgele bir geçici şifre üretir.
 */
public record UserCreateRequest(
        @NotBlank(message = "Ad soyad zorunludur.") String fullName,
        @NotBlank(message = "E-posta zorunludur.") @Email(message = "Geçerli bir e-posta giriniz.") String email,
        @ValidTrPhone String phone,
        @NotNull(message = "Rol zorunludur.") Role role,
        @ValidPassword String password) {
}
