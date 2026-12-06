package com.okulservisi.backend.auth.dto.request;

import com.okulservisi.backend.common.validation.ValidPassword;
import jakarta.validation.constraints.NotBlank;

/**
 * E-posta doğrulama + parola belirleme (güvenlik denetimi Y-1). Doğrulama bağlantısı yalnızca e-posta
 * sahibine gittiği için parola bu adımda, e-posta sahipliği kanıtlanırken belirlenir.
 */
public record VerifyEmailRequest(
        @NotBlank(message = "token zorunludur.") String token,
        @NotBlank(message = "Şifre zorunludur.") @ValidPassword String password,
        @NotBlank(message = "Şifre tekrarı zorunludur.") String passwordConfirm) {
}
