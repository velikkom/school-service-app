package com.okulservisi.backend.push.dto.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * docs/API.md §29 {@code POST /api/push/subscriptions} — tarayıcının {@code PushSubscription.toJSON()} çıktısı.
 * {@code userAgent} isteğe bağlıdır (300 karakterden uzunsa kırpılır).
 */
public record PushSubscriptionRequest(
        @NotBlank(message = "endpoint zorunludur.")
        @Size(max = 2048, message = "endpoint en fazla 2048 karakter olabilir.")
        String endpoint,
        @NotNull(message = "keys zorunludur.") @Valid Keys keys,
        String userAgent) {

    public record Keys(
            @NotBlank(message = "keys.p256dh zorunludur.")
            @Size(max = 200, message = "keys.p256dh en fazla 200 karakter olabilir.")
            String p256dh,
            @NotBlank(message = "keys.auth zorunludur.")
            @Size(max = 100, message = "keys.auth en fazla 100 karakter olabilir.")
            String auth) {
    }
}
