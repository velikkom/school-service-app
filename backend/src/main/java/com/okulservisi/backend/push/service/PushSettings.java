package com.okulservisi.backend.push.service;

import com.zerodeplibs.webpush.VAPIDKeyPair;
import com.zerodeplibs.webpush.VAPIDKeyPairs;
import com.zerodeplibs.webpush.key.PrivateKeySources;
import com.zerodeplibs.webpush.key.PublicKeySources;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.AlgorithmParameters;
import java.security.KeyFactory;
import java.security.Signature;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECParameterSpec;
import java.security.spec.ECPrivateKeySpec;
import java.util.Base64;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * VAPID anahtarlarını başlangıçta bir kez çözer ve doğrular. Değerlerden biri eksik ya da geçersizse push
 * KAPALI olur ({@link #isEnabled()} = false; {@code GET /api/push/config} → {@code {enabled:false,
 * publicKey:null}}) — başlangıç asla başarısız olmaz. Log'a anahtar içeriği yazılmaz.
 */
@Slf4j
@Component
public class PushSettings {

    private final boolean enabled;
    private final String publicKey;
    private final String subject;
    private final VAPIDKeyPair keyPair;

    public PushSettings(PushProperties properties) {
        PushProperties.Vapid vapid = properties.getVapid();
        String pub = trimToNull(vapid == null ? null : vapid.getPublicKey());
        String priv = trimToNull(vapid == null ? null : vapid.getPrivateKey());
        String sub = trimToNull(vapid == null ? null : vapid.getSubject());

        VAPIDKeyPair resolved = null;
        if (pub == null || priv == null || sub == null) {
            log.info("Web Push kapalı: VAPID_PUBLIC_KEY / VAPID_PRIVATE_KEY / VAPID_SUBJECT tanımlı değil.");
        } else if (!sub.startsWith("mailto:") && !sub.startsWith("https://")) {
            log.warn("Web Push kapalı: VAPID_SUBJECT 'mailto:' veya 'https://' ile başlamalı.");
        } else {
            try {
                resolved = buildKeyPair(pub, priv);
            } catch (Exception ex) {
                log.warn("Web Push kapalı: VAPID anahtarları geçersiz ({}).", ex.getClass().getSimpleName());
            }
        }
        this.keyPair = resolved;
        this.enabled = resolved != null;
        this.publicKey = this.enabled ? pub : null;
        this.subject = this.enabled ? sub : null;
        if (this.enabled) {
            log.info("Web Push açık (VAPID anahtarları doğrulandı).");
        }
    }

    public boolean isEnabled() {
        return enabled;
    }

    /** base64url ham açık anahtar (tarayıcıdaki {@code applicationServerKey}); kapalıyken {@code null}. */
    public String getPublicKey() {
        return publicKey;
    }

    public String getSubject() {
        return subject;
    }

    /** Kapalıyken {@code null}. */
    public VAPIDKeyPair getKeyPair() {
        return keyPair;
    }

    /**
     * Açık anahtar: 65 bayt (0x04 || X || Y); özel anahtar: 32 bayt {@code d}. İkisinin aynı çifte ait olduğu
     * bir imza/doğrulama turuyla kontrol edilir (yanlış eşleşmiş anahtarlarla tüm gönderimler 403 alırdı).
     */
    static VAPIDKeyPair buildKeyPair(String publicKeyBase64Url, String privateKeyBase64Url) throws Exception {
        byte[] pubBytes = Base64.getUrlDecoder().decode(publicKeyBase64Url);
        if (pubBytes.length != 65 || pubBytes[0] != 0x04) {
            throw new IllegalArgumentException("VAPID public key must be a 65-byte uncompressed P-256 point");
        }
        byte[] d = Base64.getUrlDecoder().decode(privateKeyBase64Url);
        if (d.length != 32) {
            throw new IllegalArgumentException("VAPID private key must be a 32-byte P-256 scalar");
        }
        AlgorithmParameters params = AlgorithmParameters.getInstance("EC");
        params.init(new ECGenParameterSpec("secp256r1"));
        ECParameterSpec spec = params.getParameterSpec(ECParameterSpec.class);
        ECPrivateKey privateKey = (ECPrivateKey) KeyFactory.getInstance("EC")
                .generatePrivate(new ECPrivateKeySpec(new BigInteger(1, d), spec));
        ECPublicKey publicKey = PublicKeySources.ofUncompressedBytes(pubBytes).extract();

        byte[] probe = "vapid-key-check".getBytes(StandardCharsets.US_ASCII);
        Signature signer = Signature.getInstance("SHA256withECDSA");
        signer.initSign(privateKey);
        signer.update(probe);
        byte[] signature = signer.sign();
        Signature verifier = Signature.getInstance("SHA256withECDSA");
        verifier.initVerify(publicKey);
        verifier.update(probe);
        if (!verifier.verify(signature)) {
            throw new IllegalArgumentException("VAPID public/private keys do not belong together");
        }
        return VAPIDKeyPairs.of(PrivateKeySources.ofECPrivateKey(privateKey),
                PublicKeySources.ofUncompressedBytes(pubBytes));
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
