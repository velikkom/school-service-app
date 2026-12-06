package com.okulservisi.backend.auth.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Güvenlik denetimi O-3: bağlanacak sağlayıcı kimliği istemciden ALINMAZ. İstek yalnızca, BFF'in
 * sunucu tarafında doğruladığı OAuth akışı sonunda backend'in ürettiği tek kullanımlık bağlama
 * biletini taşır. Eski istemcilerin gönderebileceği {@code provider}/{@code providerUserId}/
 * {@code email} alanları yok sayılır.
 */
public record SocialLinkRequest(
        @NotBlank(message = "linkTicket zorunludur.") @Size(max = 200, message = "linkTicket geçersiz.") String linkTicket) {
}
