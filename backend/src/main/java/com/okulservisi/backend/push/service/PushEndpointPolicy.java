package com.okulservisi.backend.push.service;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/**
 * Push abonelik {@code endpoint}'i için SSRF koruması (fail-closed). Sunucu bu adrese istek attığı için yalnız
 * bilinen push servislerine izin verilir:
 * <ul>
 *   <li>şema {@code https}, kullanıcı bilgisi yok, port yok ya da {@code 443};</li>
 *   <li>host bir IP sabiti değil (IPv4 / {@code [IPv6]});</li>
 *   <li>host {@code app.push.allowed-endpoint-hosts} listesinde birebir VEYA
 *       {@code app.push.allowed-endpoint-host-suffixes} listesindeki bir son ekin alt alan adı.</li>
 * </ul>
 * Listeler boşsa hiçbir endpoint kabul edilmez. Kayıtta ({@code PushSubscriptionService}) ve her gönderimden
 * önce ({@code HttpClientPushGateway}) uygulanır.
 */
@Component
public class PushEndpointPolicy {

    private static final Pattern IPV4 = Pattern.compile("^\\d{1,3}(\\.\\d{1,3}){3}$");
    private static final Pattern HOST_LABELS = Pattern.compile("^[a-z0-9-]+(\\.[a-z0-9-]+)+$");

    private final Set<String> exactHosts;
    private final List<String> suffixes;

    public PushEndpointPolicy(PushProperties properties) {
        this.exactHosts = normalize(properties.getAllowedEndpointHosts()).stream().collect(Collectors.toSet());
        this.suffixes = normalize(properties.getAllowedEndpointHostSuffixes()).stream()
                .map(s -> s.startsWith(".") ? s : "." + s)
                .toList();
    }

    /** @return endpoint izinliyse {@code null}, aksi halde kullanıcıya gösterilebilir Türkçe ret nedeni. */
    public String rejectionReason(String endpoint) {
        if (endpoint == null || endpoint.isBlank()) {
            return "endpoint zorunludur.";
        }
        URI uri;
        try {
            uri = new URI(endpoint);
        } catch (URISyntaxException ex) {
            return "endpoint geçerli bir adres değil.";
        }
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getRawUserInfo() != null) {
            return "endpoint yalnız https:// adresi olabilir.";
        }
        String rawHost = uri.getHost();
        if (rawHost == null) {
            return "endpoint geçerli bir adres değil.";
        }
        if (uri.getPort() != -1 && uri.getPort() != 443) {
            return "endpoint yalnız varsayılan https portunu kullanabilir.";
        }
        String host = rawHost.toLowerCase(Locale.ROOT);
        if (host.startsWith("[") || host.contains(":") || IPV4.matcher(host).matches()) {
            return "endpoint bir IP adresi olamaz.";
        }
        if (!HOST_LABELS.matcher(host).matches()) {
            return "endpoint geçerli bir adres değil.";
        }
        if (exactHosts.contains(host)) {
            return null;
        }
        for (String suffix : suffixes) {
            if (host.endsWith(suffix) && host.length() > suffix.length()) {
                return null;
            }
        }
        return "endpoint desteklenen bir anlık bildirim servisine ait değil.";
    }

    public boolean isAllowed(String endpoint) {
        return rejectionReason(endpoint) == null;
    }

    private static List<String> normalize(List<String> values) {
        if (values == null) {
            return List.of();
        }
        return values.stream()
                .filter(v -> v != null && !v.isBlank())
                .map(v -> v.trim().toLowerCase(Locale.ROOT))
                .toList();
    }
}
