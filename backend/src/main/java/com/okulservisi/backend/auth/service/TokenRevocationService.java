package com.okulservisi.backend.auth.service;

import com.okulservisi.backend.auth.repository.PasswordResetTokenRepository;
import com.okulservisi.backend.auth.repository.RefreshTokenRepository;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Kullanıcının tüm oturumlarını/token'larını iptal eden paylaşılan servis. Hem {@code auth}
 * (şifre/reset akışları) hem de {@code user} (rol/isActive değişikliği) modülü tarafından
 * kullanılır — docs/RBAC_MATRIX.md kural 4: "Rol veya parola değişikliğinde kullanıcının tüm
 * aktif oturumları/refresh token'ları geçersizleştirilir".
 */
@Service
@RequiredArgsConstructor
public class TokenRevocationService {

    private final RefreshTokenRepository refreshTokenRepository;
    private final PasswordResetTokenRepository passwordResetTokenRepository;
    private final com.okulservisi.backend.user.repository.UserRepository userRepository;

    /**
     * Kullanıcının TÜM oturumlarını kapatır: refresh token'lar iptal edilir ve token sürümü artırılarak
     * henüz süresi dolmamış access token'lar da anında geçersiz olur (güvenlik denetimi D-5). Parola
     * değişikliği/sıfırlama, rol değişikliği ve pasifleştirmede çağrılır.
     */
    @Transactional
    public void revokeAllRefreshTokensForUser(Long userId) {
        refreshTokenRepository.revokeAllActiveForUser(userId, Instant.now());
        // Aynı persistence context'teki yönetilen User örneği güncellenir (toplu UPDATE yerine) ki
        // çağıranın aynı transaction'da kaydettiği değişikliklerle çakışmasın.
        userRepository.findById(userId).ifPresent(user -> user.setTokenVersion(user.getTokenVersion() + 1));
    }

    /** Tek bir oturumu (refresh ailesi) kapatır: logout kapsamı. */
    @Transactional
    public void revokeSession(java.util.UUID familyId) {
        refreshTokenRepository.revokeFamily(familyId, Instant.now());
    }

    @Transactional
    public void invalidateAllUnusedPasswordResetTokensForUser(Long userId) {
        passwordResetTokenRepository.invalidateAllUnusedForUser(userId, Instant.now());
    }
}
