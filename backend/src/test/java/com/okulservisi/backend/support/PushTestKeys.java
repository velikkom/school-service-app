package com.okulservisi.backend.support;

import java.math.BigInteger;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.SecureRandom;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.util.Base64;
import java.util.UUID;

/**
 * Sprint 9 (docs/API.md §29) test yardımcıları: gerçek P-256 VAPID çifti ve tarayıcı aboneliğine benzeyen
 * {@code p256dh} (65 baytlık sıkıştırılmamış nokta) / {@code auth} (16 bayt) değerleri — her çağrıda rastgele
 * üretilir, hiçbiri gerçek ortamda kullanılmaz.
 */
public final class PushTestKeys {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Base64.Encoder B64URL = Base64.getUrlEncoder().withoutPadding();

    private PushTestKeys() {
    }

    /** {@code [publicKey, privateKey]} — {@code scripts/generate-vapid-keys.mjs} biçiminde (base64url). */
    public static String[] vapidPair() {
        KeyPair pair = generate();
        ECPublicKey pub = (ECPublicKey) pair.getPublic();
        ECPrivateKey priv = (ECPrivateKey) pair.getPrivate();
        return new String[] {B64URL.encodeToString(uncompressed(pub)), B64URL.encodeToString(fixed32(priv.getS()))};
    }

    /** Tarayıcı {@code keys.p256dh} değerine eşdeğer: base64url(0x04 || X || Y). */
    public static String p256dh() {
        return B64URL.encodeToString(uncompressed((ECPublicKey) generate().getPublic()));
    }

    /** Tarayıcı {@code keys.auth} değerine eşdeğer: 16 rastgele bayt, base64url. */
    public static String auth() {
        byte[] bytes = new byte[16];
        RANDOM.nextBytes(bytes);
        return B64URL.encodeToString(bytes);
    }

    public static String b64url(byte[] bytes) {
        return B64URL.encodeToString(bytes);
    }

    /** İzinli bir push servisinde benzersiz endpoint (varsayılan tam host listesi: fcm.googleapis.com). */
    public static String fcmEndpoint() {
        return "https://fcm.googleapis.com/fcm/send/" + UUID.randomUUID();
    }

    private static KeyPair generate() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
            generator.initialize(new ECGenParameterSpec("secp256r1"), RANDOM);
            return generator.generateKeyPair();
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static byte[] uncompressed(ECPublicKey key) {
        byte[] out = new byte[65];
        out[0] = 0x04;
        System.arraycopy(fixed32(key.getW().getAffineX()), 0, out, 1, 32);
        System.arraycopy(fixed32(key.getW().getAffineY()), 0, out, 33, 32);
        return out;
    }

    private static byte[] fixed32(BigInteger value) {
        byte[] raw = value.toByteArray();
        byte[] out = new byte[32];
        if (raw.length > 32) {
            System.arraycopy(raw, raw.length - 32, out, 0, 32);
        } else {
            System.arraycopy(raw, 0, out, 32 - raw.length, raw.length);
        }
        return out;
    }
}
