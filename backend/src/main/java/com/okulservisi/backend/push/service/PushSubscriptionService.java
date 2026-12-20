package com.okulservisi.backend.push.service;

import com.okulservisi.backend.common.exception.BadRequestException;
import com.okulservisi.backend.common.exception.ConflictException;
import com.okulservisi.backend.push.dto.request.PushSubscriptionRequest;
import com.okulservisi.backend.push.entity.PushSubscription;
import com.okulservisi.backend.push.repository.PushSubscriptionRepository;
import java.util.Base64;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * docs/API.md §29 — kullanıcının kendi Web Push abonelikleri. Aynı {@code endpoint} başka kullanıcıdaysa
 * mevcut kullanıcıya taşınır; kullanıcı başına en çok {@value #MAX_PER_USER} abonelik (en eskisi silinir).
 */
@Service
@RequiredArgsConstructor
public class PushSubscriptionService {

    public static final int MAX_PER_USER = 10;
    private static final int MAX_USER_AGENT = 300;

    private final PushSubscriptionRepository repository;
    private final PushEndpointPolicy endpointPolicy;

    /** Kayıt sonucu: {@code created=true} → {@code 201}, aksi halde {@code 200}. */
    public record SaveResult(PushSubscription subscription, boolean created) {
    }

    @Transactional
    public SaveResult subscribe(Long userId, PushSubscriptionRequest request) {
        String endpoint = request.endpoint().trim();
        validateEndpoint(endpoint);
        String p256dh = request.keys().p256dh().trim();
        String auth = request.keys().auth().trim();
        validateKey(p256dh, 65, true, "keys.p256dh");
        validateKey(auth, 16, false, "keys.auth");
        String userAgent = request.userAgent() == null || request.userAgent().isBlank() ? null
                : request.userAgent().strip();
        if (userAgent != null && userAgent.length() > MAX_USER_AGENT) {
            userAgent = userAgent.substring(0, MAX_USER_AGENT);
        }

        java.util.List<Boolean> result = repository.upsert(userId, endpoint, p256dh, auth, userAgent);
        if (result.isEmpty()) {
            throw new ConflictException("Bu bildirim aboneliği başka bir hesaba ait.");
        }
        boolean created = result.get(0);
        repository.trimToNewest(userId, MAX_PER_USER);
        PushSubscription saved = repository.findByEndpoint(endpoint)
                .orElseThrow(() -> new IllegalStateException("push subscription vanished after upsert"));
        return new SaveResult(saved, created);
    }

    /** Yalnız kendi aboneliği silinir; yoksa sessizce geçer ({@code 204}). */
    @Transactional
    public void unsubscribe(Long userId, String endpoint) {
        if (endpoint == null || endpoint.isBlank()) {
            return;
        }
        repository.deleteByUserIdAndEndpoint(userId, endpoint.trim());
    }

    private void validateEndpoint(String endpoint) {
        String reason = endpointPolicy.rejectionReason(endpoint);
        if (reason != null) {
            throw new BadRequestException(reason);
        }
    }

    /** base64url ve beklenen uzunluk (p256dh: 65 baytlık sıkıştırılmamış P-256 noktası; auth: 16 bayt). */
    private void validateKey(String value, int expectedLength, boolean uncompressedPoint, String field) {
        byte[] decoded;
        try {
            decoded = Base64.getUrlDecoder().decode(value);
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException(field + " geçerli bir base64url değeri değil.");
        }
        if (decoded.length != expectedLength || (uncompressedPoint && decoded[0] != 0x04)) {
            throw new BadRequestException(field + " geçersiz.");
        }
    }
}
