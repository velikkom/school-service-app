package com.okulservisi.backend.auth.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.okulservisi.backend.auth.security.ClientIpResolver;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

/**
 * Güvenlik denetimi Y-2: sayaçlar işlem türü ve istemci bazında ayrıdır; bir istemci başka bir istemcinin
 * geçerli girişini kilitleyemez; bellek sınırlıdır; istemci IP'si yalnızca kanıtlanmış BFF'ten kabul edilir.
 */
class RateLimiterIsolationTest {

    private static final String KEY = "Unit-Test-Only-Internal-Key-0123456789abcdef";

    @Test
    void attackerClientCannotLockOutVictimAccountFromAnotherClient() {
        RateLimiterService limiter = new RateLimiterService(Clock.systemUTC());
        for (int i = 0; i < 5; i++) {
            assertThat(limiter.tryConsume(RateLimitBucket.LOGIN_ACCOUNT_CLIENT, "203.0.113.66", "Kurban@Example.test")).isTrue();
        }
        assertThat(limiter.tryConsume(RateLimitBucket.LOGIN_ACCOUNT_CLIENT, "203.0.113.66", "kurban@example.test"))
                .as("e-posta büyük/küçük harf farkıyla sınır atlatılamaz").isFalse();
        assertThat(limiter.tryConsume(RateLimitBucket.LOGIN_ACCOUNT_CLIENT, "198.51.100.10", "kurban@example.test"))
                .as("başka istemciden gelen meşru giriş etkilenmez").isTrue();
    }

    @Test
    void bucketsAreIndependent() {
        RateLimiterService limiter = new RateLimiterService(Clock.systemUTC());
        for (int i = 0; i < 20; i++) {
            limiter.tryConsume(RateLimitBucket.RESET_PASSWORD_CLIENT, "203.0.113.5");
        }
        assertThat(limiter.tryConsume(RateLimitBucket.RESET_PASSWORD_CLIENT, "203.0.113.5")).isFalse();
        assertThat(limiter.tryConsume(RateLimitBucket.VERIFY_EMAIL_CLIENT, "203.0.113.5")).isTrue();
        assertThat(limiter.tryConsume(RateLimitBucket.LOGIN_ACCOUNT_CLIENT, "203.0.113.5", "a@example.test")).isTrue();
    }

    @Test
    void loginClientBucketCountsOnlyRecordedFailures() {
        RateLimiterService limiter = new RateLimiterService(Clock.systemUTC());
        for (int i = 0; i < 49; i++) {
            limiter.recordFailure(RateLimitBucket.LOGIN_CLIENT, "203.0.113.9");
        }
        assertThat(limiter.isLimited(RateLimitBucket.LOGIN_CLIENT, "203.0.113.9")).isFalse();
        assertThat(limiter.isLimited(RateLimitBucket.LOGIN_CLIENT, "203.0.113.9")).as("isLimited sayaç tüketmez").isFalse();
        limiter.recordFailure(RateLimitBucket.LOGIN_CLIENT, "203.0.113.9");
        assertThat(limiter.isLimited(RateLimitBucket.LOGIN_CLIENT, "203.0.113.9")).isTrue();
    }

    @Test
    void storageIsBoundedAndExpiredKeysArePurged() {
        RateLimitProperties props = new RateLimitProperties();
        props.setMaxKeys(100);
        props.setWindow(Duration.ofMinutes(15));
        Instant start = Instant.parse("2026-12-01T10:00:00Z");
        RateLimiterService limiter = new RateLimiterService(Clock.fixed(start, ZoneOffset.UTC), props);
        for (int i = 0; i < 1_000; i++) {
            limiter.tryConsume(RateLimitBucket.REGISTER_CLIENT, "10.0." + (i / 250) + "." + (i % 250));
        }
        assertThat(limiter.trackedKeyCount()).isLessThanOrEqualTo(100);

        RateLimiterService later = new RateLimiterService(Clock.fixed(start.plus(Duration.ofMinutes(16)), ZoneOffset.UTC), props);
        assertThat(later.tryConsume(RateLimitBucket.REGISTER_CLIENT, "10.0.0.1")).isTrue();
    }

    @Test
    void clientIpHeaderIsTrustedOnlyWithValidInternalKey() {
        ClientIpResolver resolver = new ClientIpResolver(KEY);

        MockHttpServletRequest spoofed = new MockHttpServletRequest();
        spoofed.setRemoteAddr("127.0.0.1");
        spoofed.addHeader("X-Forwarded-For", "6.6.6.6");
        spoofed.addHeader(ClientIpResolver.CLIENT_IP_HEADER, "6.6.6.6");
        assertThat(resolver.resolve(spoofed)).as("anahtarsız başlıklar yok sayılır").isEqualTo("127.0.0.1");

        MockHttpServletRequest wrongKey = new MockHttpServletRequest();
        wrongKey.setRemoteAddr("127.0.0.1");
        wrongKey.addHeader(ClientIpResolver.CLIENT_IP_HEADER, "6.6.6.6");
        wrongKey.addHeader(ClientIpResolver.INTERNAL_KEY_HEADER, "yanlis-anahtar");
        assertThat(resolver.resolve(wrongKey)).isEqualTo("127.0.0.1");

        MockHttpServletRequest trusted = new MockHttpServletRequest();
        trusted.setRemoteAddr("127.0.0.1");
        trusted.addHeader(ClientIpResolver.CLIENT_IP_HEADER, "198.51.100.23");
        trusted.addHeader(ClientIpResolver.INTERNAL_KEY_HEADER, KEY);
        assertThat(resolver.resolve(trusted)).isEqualTo("198.51.100.23");

        MockHttpServletRequest garbage = new MockHttpServletRequest();
        garbage.setRemoteAddr("127.0.0.1");
        garbage.addHeader(ClientIpResolver.CLIENT_IP_HEADER, "not-an-ip; drop");
        garbage.addHeader(ClientIpResolver.INTERNAL_KEY_HEADER, KEY);
        assertThat(resolver.resolve(garbage)).isEqualTo("127.0.0.1");
    }

    @Test
    void emptyInternalKeyNeverTrustsHeaders() {
        ClientIpResolver resolver = new ClientIpResolver("");
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("127.0.0.1");
        request.addHeader(ClientIpResolver.CLIENT_IP_HEADER, "198.51.100.23");
        request.addHeader(ClientIpResolver.INTERNAL_KEY_HEADER, "");
        assertThat(resolver.resolve(request)).isEqualTo("127.0.0.1");
    }
}
