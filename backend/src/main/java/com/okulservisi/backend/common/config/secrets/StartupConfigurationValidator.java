package com.okulservisi.backend.common.config.secrets;

import jakarta.annotation.PostConstruct;
import java.util.Arrays;
import lombok.RequiredArgsConstructor;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * Açılışta (ApplicationContext tamamlanmadan) dağıtım yapılandırmasını doğrular. JWT anahtarı
 * {@link com.okulservisi.backend.auth.security.JwtProperties} içinde, bootstrap admin parolası
 * {@link com.okulservisi.backend.auth.service.AdminBootstrapRunner} içinde (yalnızca kullanılacağı
 * zaman) doğrulanır. Burada kalan sırlar ve profil kuralları kontrol edilir.
 *
 * <ul>
 *   <li>{@code DB_PASSWORD}: tanımlıysa örnek değer olamaz; {@code prod} profilinde zorunludur.</li>
 *   <li>{@code INTERNAL_SERVICE_KEY}: tanımlıysa güçlü olmalı; {@code prod} profilinde zorunludur
 *       (BFF'in istemci IP'sini güvenle iletmesi ve sosyal giriş bu anahtara dayanır).</li>
 *   <li>{@code prod} profilinde {@code dev}/{@code test} profilleri aynı anda etkin olamaz.</li>
 * </ul>
 */
@Component
@RequiredArgsConstructor
public class StartupConfigurationValidator {

    static final int MIN_INTERNAL_KEY_LENGTH = 32;

    private final Environment environment;

    @PostConstruct
    public void validate() {
        boolean prod = environment.matchesProfiles("prod");
        if (prod && environment.matchesProfiles("dev | test")) {
            throw new IllegalStateException("prod profili dev/test profilleriyle birlikte etkinleştirilemez. Etkin profiller: "
                    + Arrays.toString(environment.getActiveProfiles()));
        }

        String dbPassword = environment.getProperty("spring.datasource.password", "");
        if (!dbPassword.isBlank() && SecretPolicy.isPlaceholder(dbPassword)) {
            throw new IllegalStateException("DB_PASSWORD örnek/yer tutucu bir değer içeriyor. Uygulama güvenlik nedeniyle başlatılamıyor.");
        }
        if (prod && dbPassword.isBlank()) {
            throw new IllegalStateException("prod profilinde DB_PASSWORD zorunludur. Uygulama güvenlik nedeniyle başlatılamıyor.");
        }

        String internalKey = environment.getProperty("app.security.internal-service-key", "");
        if (!internalKey.isBlank() || prod) {
            SecretPolicy.requireStrongSharedSecret("INTERNAL_SERVICE_KEY", internalKey, MIN_INTERNAL_KEY_LENGTH);
        }
    }
}
