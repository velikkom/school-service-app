package com.okulservisi.backend.auth.dto.request;

import jakarta.validation.constraints.Size;

public record RegistrationRequestRejectRequest(@Size(max = 500, message = "Gerekçe en fazla 500 karakter olabilir.") String reason) {
}
