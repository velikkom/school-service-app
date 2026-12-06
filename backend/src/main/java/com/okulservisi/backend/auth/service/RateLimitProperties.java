package com.okulservisi.backend.auth.service;

import java.time.Duration;
import java.util.EnumMap;
import java.util.Map;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * {@code app.rate-limit.*} ayarları. Varsayılanlar docs/SECURITY.md "Hız sınırlama" tablosuyla aynıdır.
 * {@code limits} anahtarları {@link RateLimitBucket} adlarıdır (ör. {@code LOGIN_CLIENT: 50}).
 */
@Getter
@Setter
@Component
@ConfigurationProperties(prefix = "app.rate-limit")
public class RateLimitProperties {

    /** Kaydırmalı pencere uzunluğu. */
    private Duration window = Duration.ofMinutes(15);
    /** Bellekte tutulacak en fazla anahtar sayısı (aşılırsa en uzun süre kullanılmayan anahtar atılır). */
    private int maxKeys = 100_000;
    private Map<RateLimitBucket, Integer> limits = new EnumMap<>(RateLimitBucket.class);

    public int limitFor(RateLimitBucket bucket) {
        Integer configured = limits.get(bucket);
        return configured != null ? configured : defaultLimit(bucket);
    }

    static int defaultLimit(RateLimitBucket bucket) {
        return switch (bucket) {
            case LOGIN_ACCOUNT_CLIENT, FORGOT_PASSWORD_ACCOUNT_CLIENT, REGISTER_ACCOUNT_CLIENT -> 5;
            case LOGIN_CLIENT -> 50;
            case FORGOT_PASSWORD_CLIENT, REGISTER_CLIENT, RESET_PASSWORD_CLIENT, VERIFY_EMAIL_CLIENT -> 20;
        };
    }
}
