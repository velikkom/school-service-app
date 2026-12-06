package com.okulservisi.backend.auth.service.impl;

import com.okulservisi.backend.auth.entity.RefreshToken;
import com.okulservisi.backend.auth.repository.RefreshTokenRepository;
import com.okulservisi.backend.auth.dto.request.LoginRequest;
import com.okulservisi.backend.auth.dto.response.LoginResponse;
import com.okulservisi.backend.auth.dto.request.LogoutRequest;
import com.okulservisi.backend.auth.dto.response.MeResponse;
import com.okulservisi.backend.auth.dto.request.RefreshRequest;
import com.okulservisi.backend.auth.dto.response.RefreshResponse;
import com.okulservisi.backend.auth.dto.response.UserSummaryDto;
import com.okulservisi.backend.auth.security.AuthenticatedUser;
import com.okulservisi.backend.auth.service.AuthService;
import com.okulservisi.backend.auth.service.RateLimitBucket;
import com.okulservisi.backend.auth.service.RateLimiterService;
import com.okulservisi.backend.auth.security.JwtProperties;
import com.okulservisi.backend.auth.security.JwtService;
import com.okulservisi.backend.auth.security.OpaqueTokenGenerator;
import com.okulservisi.backend.common.exception.TooManyRequestsException;
import com.okulservisi.backend.common.exception.UnauthorizedException;
import com.okulservisi.backend.user.entity.User;
import com.okulservisi.backend.user.repository.UserRepository;
import java.time.Instant;
import java.util.UUID;
import java.util.Optional;
import java.time.temporal.ChronoUnit;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Oturum/token yaşam döngüsü: login/refresh/logout/me. Parola yönetimi (changePassword/
 * forgotPassword/resetPassword) {@link PasswordManagementService}'te — iki bağımsız sorumluluk,
 * ayrı sınıf (mimari bulgu #8).
 */
@Service
@RequiredArgsConstructor
public class AuthServiceImpl implements AuthService {

    private static final String GENERIC_LOGIN_ERROR = "E-posta veya şifre hatalı.";
    /** Eşzamanlı yenileme toleransı (iki sekme/iki BFF isteği aynı refresh çerezini gönderdiğinde). */
    static final long ROTATION_GRACE_SECONDS = 30;

    private volatile String dummyHash;

    private final UserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final JwtProperties jwtProperties;
    private final OpaqueTokenGenerator opaqueTokenGenerator;
    private final RateLimiterService rateLimiterService;

    @Override
    @Transactional
    public LoginResponse login(LoginRequest request, String clientIp) {
        // İki bağımsız sınır: aynı istemci+hesap (brute force) ve aynı istemcinin tüm hesaplara
        // denemeleri (parola püskürtme). Başka bir istemcinin denemeleri bu kullanıcıyı kilitlemez (Y-2).
        // İstemci bazlı sınır yalnızca BAŞARISIZ denemeleri sayar (başarılı girişler paylaşılan IP'deki
        // meşru kullanıcıları tüketmez).
        if (rateLimiterService.isLimited(RateLimitBucket.LOGIN_CLIENT, clientIp)
                || !rateLimiterService.tryConsume(RateLimitBucket.LOGIN_ACCOUNT_CLIENT, clientIp, request.email())) {
            throw new TooManyRequestsException("Çok fazla deneme yapıldı, lütfen daha sonra tekrar deneyin.");
        }
        Optional<User> found = userRepository.findByEmailIgnoreCase(request.email());
        // D-4: kullanıcı yoksa da aynı maliyette bir BCrypt doğrulaması yapılır; yanıt süresi hesabın
        // varlığını ele vermez. Pasif kullanıcıda da parola doğrulanır (aynı iş, aynı genel hata).
        String hashToCheck = found.map(User::getPasswordHash).orElse(dummyPasswordHash());
        boolean passwordMatches = passwordEncoder.matches(request.password(), hashToCheck);
        if (found.isEmpty() || !found.get().isActive() || !passwordMatches) {
            rateLimiterService.recordFailure(RateLimitBucket.LOGIN_CLIENT, clientIp);
            throw new UnauthorizedException(GENERIC_LOGIN_ERROR);
        }
        User user = found.get();
        rateLimiterService.reset(RateLimitBucket.LOGIN_ACCOUNT_CLIENT, clientIp, request.email());
        boolean rememberMe = Boolean.TRUE.equals(request.rememberMe());
        IssuedRefreshToken issued = issueRefreshToken(user, rememberMe);
        String accessToken = accessTokenFor(user, issued.familyId());
        UserSummaryDto summary = new UserSummaryDto(user.getId(), user.getFullName(), user.getEmail(), user.getRole());
        return new LoginResponse(accessToken, issued.rawToken(), issued.expiresAt(), summary);
    }

    /**
     * Refresh rotasyonu ve yeniden kullanım tespiti (güvenlik denetimi D-5):
     * <ol>
     *   <li>Güncel token: iptal edilir ({@code rotated_at}), aynı aile ve aynı mutlak bitişle yeni token
     *       üretilir. Oturum süresi yenilemeyle uzamaz.</li>
     *   <li>Az önce ({@value #ROTATION_GRACE_SECONDS} sn içinde) yenilenmiş token ve aile hâlâ açık:
     *       iki sekmenin/eşzamanlı BFF isteğinin aynı çerezle yenilemesidir; yalnızca yeni access token
     *       verilir, yeni refresh token üretilmez (oturum kapanmaz).</li>
     *   <li>Daha önce yenilenmiş bir token pencere dışında tekrar kullanılırsa çalınmış kabul edilir:
     *       tüm aile (oturum) iptal edilir.</li>
     * </ol>
     */
    @Override
    // Yeniden kullanım tespitinde aile iptali 401 ile birlikte KALICI olmalı: UnauthorizedException geri alma yapmaz.
    // (Diğer 401 dalları veri değiştirmez.)
    @Transactional(noRollbackFor = UnauthorizedException.class)
    public RefreshResponse refresh(RefreshRequest request) {
        String tokenHash = opaqueTokenGenerator.hash(request.refreshToken());
        RefreshToken current = refreshTokenRepository.findByTokenHashForUpdate(tokenHash)
                .orElseThrow(() -> new UnauthorizedException("Geçersiz oturum, lütfen tekrar giriş yapın."));
        Instant now = Instant.now();
        User user = current.getUser();
        if (!current.getExpiresAt().isAfter(now) || !user.isActive()) {
            throw new UnauthorizedException("Oturumunuzun süresi doldu, lütfen tekrar giriş yapın.");
        }
        if (current.getRevokedAt() != null) {
            boolean rotatedRecently = current.getRotatedAt() != null
                    && !current.getRotatedAt().isBefore(now.minusSeconds(ROTATION_GRACE_SECONDS));
            if (rotatedRecently && refreshTokenRepository.isSessionActive(current.getFamilyId(), user.getId(), now)) {
                return new RefreshResponse(accessTokenFor(user, current.getFamilyId()), null,
                        current.getExpiresAt(), current.isRememberMe());
            }
            if (current.getRotatedAt() != null) {
                // Yenilenmiş (artık geçersiz) token tekrar geldi: token çalınmış olabilir, oturum kapatılır.
                refreshTokenRepository.revokeFamily(current.getFamilyId(), now);
            }
            throw new UnauthorizedException("Oturumunuzun süresi doldu, lütfen tekrar giriş yapın.");
        }
        current.setRevokedAt(now);
        current.setRotatedAt(now);
        refreshTokenRepository.save(current);
        IssuedRefreshToken next = saveRefreshToken(user, current.getFamilyId(), current.getExpiresAt(), current.isRememberMe());
        return new RefreshResponse(accessTokenFor(user, current.getFamilyId()), next.rawToken(), next.expiresAt(),
                current.isRememberMe());
    }

    /**
     * Logout kapsamı: bu refresh token'ın ait olduğu oturumun (aile) tüm refresh token'ları ve o oturuma
     * bağlı access token'lar ({@code sid}) geçersiz olur. Kullanıcının diğer cihazlarındaki oturumları
     * etkilenmez.
     */
    @Override
    @Transactional
    public void logout(AuthenticatedUser principal, LogoutRequest request) {
        String tokenHash = opaqueTokenGenerator.hash(request.refreshToken());
        refreshTokenRepository.findByTokenHash(tokenHash).ifPresent(rt -> {
            if (!rt.getUser().getId().equals(principal.getUserId())) {
                // Başka bir kullanıcının token'ı — sessizce yok say (bilgi sızdırmadan no-op).
                return;
            }
            refreshTokenRepository.revokeFamily(rt.getFamilyId(), Instant.now());
        });
    }

    @Override
    public MeResponse me(AuthenticatedUser principal) {
        User user = userRepository.findById(principal.getUserId())
                .orElseThrow(() -> new UnauthorizedException("Kullanıcı bulunamadı."));
        return new MeResponse(user.getId(), user.getFullName(), user.getEmail(), user.getPhone(), user.getRole());
    }

    /**
     * {@link SocialAuthService} tarafından, zaten bağlı bir {@code oauth_identity} için normal
     * {@code login()} ile AYNI token üretimini tekrar etmeden kullanır (bkz. docs/SECURITY.md
     * "Sosyal giriş"). Sosyal girişte "beni hatırla" checkbox'ı YOKTUR, her zaman en kısa/güvenli
     * tavan ({@code rememberMe=false}) uygulanır. Rate limit burada uygulanmaz — bu çağrı sadece
     * provider tarafından ZATEN doğrulanmış, DB'de önceden bağlanmış bir kimlik için çalışır.
     */
    @Override
    @Transactional
    public LoginResponse issueTokensForUser(User user) {
        IssuedRefreshToken issued = issueRefreshToken(user, false);
        String accessToken = accessTokenFor(user, issued.familyId());
        UserSummaryDto summary = new UserSummaryDto(user.getId(), user.getFullName(), user.getEmail(), user.getRole());
        return new LoginResponse(accessToken, issued.rawToken(), issued.expiresAt(), summary);
    }

    /**
     * @param rememberMe true ise {@code refreshTokenTtlDaysRememberMe} (varsayılan 30 gün),
     *                   değilse {@code refreshTokenTtlDays} (varsayılan 1 gün) kullanılır
     *                   (bkz. docs/SECURITY.md "Beni hatırla").
     */
    private IssuedRefreshToken issueRefreshToken(User user, boolean rememberMe) {
        long ttlDays = rememberMe ? jwtProperties.getRefreshTokenTtlDaysRememberMe() : jwtProperties.getRefreshTokenTtlDays();
        Instant expiresAt = Instant.now().plus(ttlDays, ChronoUnit.DAYS);
        return saveRefreshToken(user, UUID.randomUUID(), expiresAt, rememberMe);
    }

    private IssuedRefreshToken saveRefreshToken(User user, UUID familyId, Instant expiresAt, boolean rememberMe) {
        String rawToken = opaqueTokenGenerator.generate();
        RefreshToken refreshToken = new RefreshToken();
        refreshToken.setUser(user);
        refreshToken.setTokenHash(opaqueTokenGenerator.hash(rawToken));
        refreshToken.setExpiresAt(expiresAt);
        refreshToken.setFamilyId(familyId);
        refreshToken.setRememberMe(rememberMe);
        refreshTokenRepository.save(refreshToken);
        return new IssuedRefreshToken(rawToken, expiresAt, familyId);
    }

    private String accessTokenFor(User user, UUID sessionId) {
        return jwtService.generateAccessToken(user.getId(), user.getEmail(), user.getRole(), sessionId, user.getTokenVersion());
    }

    /** Var olmayan kullanıcı için zamanlama eşitleyici; uygulama başına bir kez üretilir. */
    private String dummyPasswordHash() {
        String hash = dummyHash;
        if (hash == null) {
            hash = passwordEncoder.encode(UUID.randomUUID().toString());
            dummyHash = hash;
        }
        return hash;
    }

    private record IssuedRefreshToken(String rawToken, Instant expiresAt, UUID familyId) {
    }
}
