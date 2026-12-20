package com.okulservisi.backend.push;

import static org.assertj.core.api.Assertions.assertThat;

import com.okulservisi.backend.push.service.PushProperties;
import com.okulservisi.backend.push.service.PushSettings;
import com.okulservisi.backend.support.PushTestKeys;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

/**
 * Sprint 9 — docs/API.md §29: VAPID anahtarları başlangıçta doğrulanır; eksik/geçersiz/uyumsuz çiftte push
 * KAPALI olur (başlangıç asla başarısız olmaz, açık anahtar dışarı verilmez).
 */
class PushSettingsTest {

    private static PushSettings settings(String pub, String priv, String subject) {
        PushProperties properties = new PushProperties();
        properties.getVapid().setPublicKey(pub);
        properties.getVapid().setPrivateKey(priv);
        properties.getVapid().setSubject(subject);
        return new PushSettings(properties);
    }

    @Test
    void validPair_enabled_exposesPublicKeyAndSubject() {
        String[] pair = PushTestKeys.vapidPair();
        PushSettings s = settings(" " + pair[0] + " ", pair[1], "mailto:ops@example.test");
        assertThat(s.isEnabled()).isTrue();
        assertThat(s.getPublicKey()).isEqualTo(pair[0]);
        assertThat(s.getSubject()).isEqualTo("mailto:ops@example.test");
        assertThat(s.getKeyPair()).isNotNull();
    }

    @Test
    void httpsSubjectAccepted() {
        String[] pair = PushTestKeys.vapidPair();
        assertThat(settings(pair[0], pair[1], "https://servis.example.test").isEnabled()).isTrue();
    }

    @Test
    void mismatchedPair_disabled() {
        String[] a = PushTestKeys.vapidPair();
        String[] b = PushTestKeys.vapidPair();
        assertDisabled(settings(a[0], b[1], "mailto:ops@example.test"));
    }

    @Test
    void missingValues_disabled() {
        String[] pair = PushTestKeys.vapidPair();
        assertDisabled(settings(null, null, null));
        assertDisabled(settings("", "", ""));
        assertDisabled(settings(pair[0], pair[1], null));
        assertDisabled(settings(pair[0], "  ", "mailto:a@b.test"));
        assertDisabled(settings(null, pair[1], "mailto:a@b.test"));
    }

    @Test
    void badSubject_disabled() {
        String[] pair = PushTestKeys.vapidPair();
        assertDisabled(settings(pair[0], pair[1], "ops@example.test"));
        assertDisabled(settings(pair[0], pair[1], "http://example.test"));
    }

    @Test
    void malformedKeys_disabled() {
        String[] pair = PushTestKeys.vapidPair();
        byte[] compressed = new byte[33];
        compressed[0] = 0x02;
        byte[] wrongPrefix = new byte[65];
        wrongPrefix[0] = 0x05;
        assertDisabled(settings("%%%not-base64%%%", pair[1], "mailto:a@b.test"));
        assertDisabled(settings(PushTestKeys.b64url(compressed), pair[1], "mailto:a@b.test"));
        assertDisabled(settings(PushTestKeys.b64url(wrongPrefix), pair[1], "mailto:a@b.test"));
        assertDisabled(settings(pair[0], PushTestKeys.b64url(new byte[33]), "mailto:a@b.test"));
        assertDisabled(settings(pair[0], PushTestKeys.b64url(new byte[31]), "mailto:a@b.test"));
        byte[] notOnCurve = new byte[65];
        Arrays.fill(notOnCurve, (byte) 1);
        notOnCurve[0] = 0x04;
        assertDisabled(settings(PushTestKeys.b64url(notOnCurve), pair[1], "mailto:a@b.test"));
    }

    private static void assertDisabled(PushSettings s) {
        assertThat(s.isEnabled()).isFalse();
        assertThat(s.getPublicKey()).isNull();
        assertThat(s.getSubject()).isNull();
        assertThat(s.getKeyPair()).isNull();
    }
}
