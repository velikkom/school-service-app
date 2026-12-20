package com.okulservisi.backend.push;

import static org.assertj.core.api.Assertions.assertThat;

import com.okulservisi.backend.push.service.PushEndpointPolicy;
import com.okulservisi.backend.push.service.PushProperties;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Sprint 9 — docs/API.md §29 / SECURITY.md "Web Push": abonelik endpoint'i için SSRF izin listesi
 * (fail-closed; birebir host + alt alan son eki). Varsayılanlar application.yml ile aynıdır.
 */
class PushEndpointPolicyTest {

    private static PushEndpointPolicy policy(List<String> hosts, List<String> suffixes) {
        PushProperties properties = new PushProperties();
        properties.setAllowedEndpointHosts(hosts == null ? null : new ArrayList<>(hosts));
        properties.setAllowedEndpointHostSuffixes(suffixes == null ? null : new ArrayList<>(suffixes));
        return new PushEndpointPolicy(properties);
    }

    private static PushEndpointPolicy defaults() {
        return policy(List.of("fcm.googleapis.com", "updates.push.services.mozilla.com", "web.push.apple.com"),
                List.of("notify.windows.com", "push.apple.com"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "https://fcm.googleapis.com/fcm/send/abc",
            "https://FCM.googleapis.com/fcm/send/abc",
            "https://fcm.googleapis.com:443/fcm/send/abc",
            "https://updates.push.services.mozilla.com/wpush/v2/xyz",
            "https://web.push.apple.com/QGx",
            "https://wns2-par02p.notify.windows.com/w/?token=AbC",
            "https://api.push.apple.com/3/device/x"})
    void allowsKnownPushServices(String endpoint) {
        assertThat(defaults().rejectionReason(endpoint)).isNull();
        assertThat(defaults().isAllowed(endpoint)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "http://fcm.googleapis.com/fcm/send/abc",
            "ftp://fcm.googleapis.com/x",
            "https://user:pw@fcm.googleapis.com/fcm/send/abc",
            "https://fcm.googleapis.com:8443/fcm/send/abc",
            "https://fcm.googleapis.com:80/fcm/send/abc",
            "https://127.0.0.1/fcm/send/abc",
            "https://10.0.0.5/x",
            "https://169.254.169.254/latest/meta-data",
            "https://[::1]/x",
            "https://localhost/x",
            "https://evil.fcm.googleapis.com/fcm/send/abc",
            "https://fcm.googleapis.com.evil.test/fcm/send/abc",
            "https://notify.windows.com/x",
            "https://evilnotify.windows.com/x",
            "https://push.apple.com.evil.test/x",
            "https://example.com/x",
            "not a uri",
            "/relative/path",
            "https:///nohost",
            "",
            "   "})
    void rejectsEverythingElse(String endpoint) {
        assertThat(defaults().rejectionReason(endpoint)).as(endpoint).isNotNull();
        assertThat(defaults().isAllowed(endpoint)).isFalse();
    }

    @Test
    void rejectsNull() {
        assertThat(defaults().isAllowed(null)).isFalse();
    }

    @Test
    void emptyOrNullListsRejectEverything_failClosed() {
        assertThat(policy(List.of(), List.of()).isAllowed("https://fcm.googleapis.com/fcm/send/a")).isFalse();
        assertThat(policy(null, null).isAllowed("https://fcm.googleapis.com/fcm/send/a")).isFalse();
        assertThat(policy(List.of(" ", ""), List.of("")).isAllowed("https://fcm.googleapis.com/fcm/send/a"))
                .isFalse();
    }

    @Test
    void listsAreTrimmedAndCaseInsensitive_suffixMayHaveLeadingDot() {
        PushEndpointPolicy p = policy(List.of("  Push.Example.COM "), List.of(".Notify.Example.org"));
        assertThat(p.isAllowed("https://push.example.com/a")).isTrue();
        assertThat(p.isAllowed("https://a.notify.example.org/a")).isTrue();
        assertThat(p.isAllowed("https://notify.example.org/a")).as("son ekin kendisi alt alan değildir").isFalse();
        assertThat(p.isAllowed("https://sub.push.example.com/a")).as("tam host listesi alt alanı kapsamaz")
                .isFalse();
    }

    @Test
    void rejectionReasonsAreSpecific() {
        PushEndpointPolicy p = defaults();
        assertThat(p.rejectionReason("http://fcm.googleapis.com/x")).contains("https");
        assertThat(p.rejectionReason("https://fcm.googleapis.com:8443/x")).contains("port");
        assertThat(p.rejectionReason("https://127.0.0.1/x")).contains("IP");
        assertThat(p.rejectionReason("https://example.com/x")).contains("desteklenen");
    }
}
