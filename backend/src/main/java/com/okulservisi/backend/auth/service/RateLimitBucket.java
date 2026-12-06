package com.okulservisi.backend.auth.service;

/**
 * Hız sınırlama kovaları (bkz. docs/SECURITY.md "Hız sınırlama", güvenlik denetimi Y-2). Her işlem
 * kendi sayaç ad alanını kullanır; örn. şifremi-unuttum istekleri giriş sayacını TÜKETMEZ.
 *
 * <ul>
 *   <li>{@code *_ACCOUNT_CLIENT}: aynı istemci (IP) + aynı hesap (e-posta). Başka bir istemciden gelen
 *       geçerli girişi ETKİLEMEZ (hedefli kilitleme yok).</li>
 *   <li>{@code *_CLIENT}: aynı istemcinin (IP) tüm hesaplara yaptığı denemeler (parola püskürtme ve
 *       token tahmini sınırı).</li>
 * </ul>
 */
public enum RateLimitBucket {
    LOGIN_ACCOUNT_CLIENT("login-ac"),
    /** Yalnızca başarısız girişleri sayar. */
    LOGIN_CLIENT("login-c"),
    FORGOT_PASSWORD_ACCOUNT_CLIENT("forgot-ac"),
    FORGOT_PASSWORD_CLIENT("forgot-c"),
    REGISTER_ACCOUNT_CLIENT("register-ac"),
    REGISTER_CLIENT("register-c"),
    RESET_PASSWORD_CLIENT("reset-c"),
    VERIFY_EMAIL_CLIENT("verify-c");

    private final String prefix;

    RateLimitBucket(String prefix) {
        this.prefix = prefix;
    }

    public String prefix() {
        return prefix;
    }
}
