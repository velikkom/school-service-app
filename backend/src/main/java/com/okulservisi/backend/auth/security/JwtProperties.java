package com.okulservisi.backend.auth.security;

import com.okulservisi.backend.common.config.secrets.SecretPolicy;
import jakarta.annotation.PostConstruct;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * JWT ayarları. docs/SECURITY.md kuralı: {@code JWT_SECRET} geçersizse (örnek değer, Base64 değil,
 * 32 bayttan kısa) uygulama başlarken fail-fast hata verir. Bu kontrol bean oluşturulurken ({@code @PostConstruct}) yapılır,
 * yani ApplicationContext tamamlanmadan (ilk bean refresh aşamasında) başarısız olur ve uygulama
 * hiçbir isteği kabul etmeden kapanır.
 */
@Getter
@Setter
@Component
@ConfigurationProperties(prefix = "app.jwt")
public class JwtProperties {

    /** Base64 kodlu, çözüldüğünde en az 32 bayt (256 bit) rastgele değer. */
    private String secret;
    @lombok.Getter(lombok.AccessLevel.NONE)
    @lombok.Setter(lombok.AccessLevel.NONE)
    private byte[] keyBytes;
    private long accessTokenTtlMinutes = 15;
    private long refreshTokenTtlDays = 7;
    /** "Beni hatırla" işaretlendiğinde kullanılan, daha uzun refresh token TTL'i (bkz. docs/SECURITY.md). */
    private long refreshTokenTtlDaysRememberMe = 30;

    /**
     * Örnek/yer tutucu, Base64 olmayan, çözüldüğünde 32 bayttan kısa veya düşük entropili anahtarlar
     * reddedilir (bkz. {@link SecretPolicy#requireBase64Key}). Önceki sürüm Base64 çözülemeyen
     * değerleri düz UTF-8 bayt olarak kabul ediyordu; bu geri dönüş kaldırıldı (geçiş: docs/SECURITY.md).
     */
    @PostConstruct
    public void validate() {
        keyBytes = SecretPolicy.requireBase64Key("JWT_SECRET", secret);
    }

    /** Doğrulanmış (Base64 çözülmüş) imzalama anahtarı. */
    public byte[] resolveKeyBytes() {
        if (keyBytes == null) {
            validate();
        }
        return keyBytes.clone();
    }
}
