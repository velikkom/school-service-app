package com.okulservisi.backend.auth.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Bellek içi, kaydırmalı pencere (sliding window) hız sınırlayıcı (bkz. docs/SECURITY.md "Hız
 * sınırlama", güvenlik denetimi Y-2).
 *
 * <ul>
 *   <li>Her işlem ayrı bir {@link RateLimitBucket} kovası kullanır; giriş, şifremi unuttum ve kayıt
 *       sayaçları birbirini tüketmez.</li>
 *   <li>Hesap bazlı kovalar istemci (IP) ile birlikte anahtarlanır: bir istemcinin başarısız
 *       denemeleri, başka bir istemciden gelen geçerli girişi engellemez. İstemci IP'si yalnızca
 *       doğrulanmış BFF'ten kabul edilir (bkz. {@code ClientIpResolver}).</li>
 *   <li>Depolama sınırlıdır: süresi dolan denemeler atılır, anahtar sayısı {@code maxKeys}'i aşarsa en
 *       uzun süre kullanılmayan anahtar çıkarılır (LRU). Böylece rastgele anahtarlarla bellek
 *       tüketilemez.</li>
 * </ul>
 *
 * <p>Tek uygulama instance'ı için tasarlanmıştır (mevcut dağıtım modeli). Birden fazla instance
 * çalıştırılırsa sayaçlar instance başına tutulur; bu durumda paylaşılan bir depo (Redis/Bucket4j
 * veya PostgreSQL) gerekir (bkz. docs/SECURITY.md).
 */
@Service
public class RateLimiterService {

    private final Clock clock;
    private final RateLimitProperties properties;
    private final LinkedHashMap<String, Deque<Instant>> attemptsByKey;

    @Autowired
    public RateLimiterService(Clock clock, RateLimitProperties properties) {
        this.clock = clock;
        this.properties = properties;
        this.attemptsByKey = new LinkedHashMap<>(1024, 0.75f, true);
    }

    /** Birim testleri ve varsayılan ayarlar için. */
    public RateLimiterService(Clock clock) {
        this(clock, new RateLimitProperties());
    }

    /**
     * @param parts anahtar parçaları (ör. istemci IP'si, e-posta); e-postalar küçük harfe çevrilir
     * @return true ise istek izinli (ve bir deneme olarak kaydedilir); false ise limit aşıldı
     */
    public boolean tryConsume(RateLimitBucket bucket, String... parts) {
        String key = key(bucket, parts);
        Instant now = clock.instant();
        Instant windowStart = now.minus(properties.getWindow());
        int limit = properties.limitFor(bucket);
        synchronized (attemptsByKey) {
            Deque<Instant> attempts = attemptsByKey.computeIfAbsent(key, k -> new ArrayDeque<>());
            while (!attempts.isEmpty() && attempts.peekFirst().isBefore(windowStart)) {
                attempts.pollFirst();
            }
            if (attempts.size() >= limit) {
                return false;
            }
            attempts.addLast(now);
            evictIfNeeded(windowStart);
            return true;
        }
    }

    /** Sayacı tüketmeden, anahtarın şu an sınırda olup olmadığını söyler. */
    public boolean isLimited(RateLimitBucket bucket, String... parts) {
        String key = key(bucket, parts);
        Instant windowStart = clock.instant().minus(properties.getWindow());
        synchronized (attemptsByKey) {
            Deque<Instant> attempts = attemptsByKey.get(key);
            if (attempts == null) {
                return false;
            }
            while (!attempts.isEmpty() && attempts.peekFirst().isBefore(windowStart)) {
                attempts.pollFirst();
            }
            return attempts.size() >= properties.limitFor(bucket);
        }
    }

    /** Yalnızca başarısız denemeleri sayan kovalar için (ör. istemci bazlı giriş sınırı). */
    public void recordFailure(RateLimitBucket bucket, String... parts) {
        tryConsume(bucket, parts);
    }

    /** Başarılı işlemde o anahtarın sayacını sıfırlar. */
    public void reset(RateLimitBucket bucket, String... parts) {
        synchronized (attemptsByKey) {
            attemptsByKey.remove(key(bucket, parts));
        }
    }

    /** Geriye dönük uyumluluk: giriş kovası (istemci + hesap). */
    public boolean tryConsume(String ip, String email) {
        return tryConsume(RateLimitBucket.LOGIN_ACCOUNT_CLIENT, ip, email);
    }

    /** Geriye dönük uyumluluk: giriş kovası (istemci + hesap). */
    public void reset(String ip, String email) {
        reset(RateLimitBucket.LOGIN_ACCOUNT_CLIENT, ip, email);
    }

    /** Test/izleme amaçlı: bellekteki anahtar sayısı. */
    public int trackedKeyCount() {
        synchronized (attemptsByKey) {
            return attemptsByKey.size();
        }
    }

    private void evictIfNeeded(Instant windowStart) {
        int max = Math.max(1, properties.getMaxKeys());
        if (attemptsByKey.size() <= max) {
            return;
        }
        // Önce süresi tamamen dolmuş anahtarlar, sonra gerekirse en uzun süre kullanılmayanlar atılır.
        Iterator<Map.Entry<String, Deque<Instant>>> it = attemptsByKey.entrySet().iterator();
        while (it.hasNext() && attemptsByKey.size() > max) {
            Map.Entry<String, Deque<Instant>> e = it.next();
            Instant last = e.getValue().peekLast();
            if (last == null || last.isBefore(windowStart)) {
                it.remove();
            }
        }
        it = attemptsByKey.entrySet().iterator();
        while (it.hasNext() && attemptsByKey.size() > max) {
            it.next();
            it.remove();
        }
    }

    private static String key(RateLimitBucket bucket, String... parts) {
        StringBuilder sb = new StringBuilder(bucket.prefix());
        for (String part : parts) {
            sb.append('|').append(part == null ? "" : part.trim().toLowerCase(Locale.ROOT));
        }
        return sb.toString();
    }

    Duration window() {
        return properties.getWindow();
    }
}
