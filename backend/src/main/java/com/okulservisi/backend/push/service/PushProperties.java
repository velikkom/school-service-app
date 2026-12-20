package com.okulservisi.backend.push.service;

import java.util.ArrayList;
import java.util.List;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * docs/API.md §29 — Web Push ayarları ({@code app.push.*}, application.yml'de {@code VAPID_PUBLIC_KEY} /
 * {@code VAPID_PRIVATE_KEY} / {@code VAPID_SUBJECT} ortam değişkenlerine bağlı). Anahtarlar
 * {@code scripts/generate-vapid-keys.mjs} biçimindedir: açık anahtar 65 baytlık sıkıştırılmamış P-256 noktası,
 * özel anahtar 32 baytlık {@code d} skaleri; ikisi de base64url. Eksik/geçersizse push kapalıdır, uygulama
 * yine açılır (bkz. {@link PushSettings}).
 */
@Getter
@Setter
@Component
@ConfigurationProperties(prefix = "app.push")
public class PushProperties {

    private Vapid vapid = new Vapid();

    /**
     * SSRF koruması (bkz. {@link PushEndpointPolicy}): abonelik {@code endpoint} host'u bu listede BİREBİR yer
     * almalı ya da {@link #allowedEndpointHostSuffixes} ile eşleşmelidir. İki liste de boşsa hiçbir abonelik
     * kabul edilmez (fail-closed).
     */
    private List<String> allowedEndpointHosts = new ArrayList<>();

    /** Alt alan adı eşleşmesi için son ekler (örn. {@code notify.windows.com} → {@code *.notify.windows.com}). */
    private List<String> allowedEndpointHostSuffixes = new ArrayList<>();

    @Getter
    @Setter
    public static class Vapid {
        private String publicKey;
        private String privateKey;
        private String subject;
    }
}
