package com.okulservisi.backend.auth.dto.request;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * docs/API.md "1. Auth" / docs/SECURITY.md "Kayıt talebi ve ADMIN onayı". {@code role}/
 * {@code isActive}/{@code approved} alanları BİLEREK YOKTUR — bu alanları her zaman ADMIN,
 * ayrı bir onay adımında belirler.
 *
 * <p>Güvenlik denetimi Y-1: parola bu istekte ALINMAZ. Parola, e-posta sahipliği doğrulandıktan
 * sonra yalnızca doğrulama bağlantısıyla ({@link VerifyEmailRequest}) belirlenir. Eski istemcilerin
 * gönderebileceği {@code password}/{@code passwordConfirm} alanları yok sayılır.
 */
public record RegistrationRequestCreateRequest(
        @NotBlank(message = "Ad zorunludur.") @Size(max = 100, message = "Ad en fazla 100 karakter olabilir.") String firstName,
        @NotBlank(message = "Soyad zorunludur.") @Size(max = 100, message = "Soyad en fazla 100 karakter olabilir.") String lastName,
        @NotBlank(message = "E-posta zorunludur.") @Email(message = "Geçerli bir e-posta giriniz.")
        @Size(max = 255, message = "E-posta en fazla 255 karakter olabilir.") String email) {
}
