package com.okulservisi.backend.auth.dto.response;

import java.time.Instant;

/**
 * Refresh rotasyonu (güvenlik denetimi D-5): her başarılı yenilemede yeni bir refresh token döner.
 * {@code refreshToken} yalnızca eşzamanlı-yenileme toleransı penceresinde (aynı token'ın birkaç saniye
 * içinde ikinci kez kullanılması, ör. iki sekme) {@code null} olabilir; BFF bu durumda mevcut çerezi
 * korur. {@code rememberMe} ve {@code refreshTokenExpiresAt}, BFF'in çerez kalıcılığını korumak içindir.
 */
public record RefreshResponse(String accessToken, String refreshToken, Instant refreshTokenExpiresAt, boolean rememberMe) {

    public RefreshResponse(String accessToken) {
        this(accessToken, null, null, false);
    }
}
