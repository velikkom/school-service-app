package com.okulservisi.backend.auth.dto.request;

import com.okulservisi.backend.common.validation.ValidPassword;
import jakarta.validation.constraints.NotBlank;

public record ChangePasswordRequest(
        @NotBlank(message = "Mevcut şifre zorunludur.") String currentPassword,
        @NotBlank(message = "Yeni şifre zorunludur.") @ValidPassword String newPassword) {
}
