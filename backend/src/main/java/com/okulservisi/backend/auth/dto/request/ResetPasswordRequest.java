package com.okulservisi.backend.auth.dto.request;

import com.okulservisi.backend.common.validation.ValidPassword;
import jakarta.validation.constraints.NotBlank;

public record ResetPasswordRequest(
        @NotBlank(message = "token zorunludur.") String token,
        @NotBlank(message = "Yeni şifre zorunludur.") @ValidPassword String newPassword) {
}
