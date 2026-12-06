package com.okulservisi.backend.auth.security;

import jakarta.servlet.http.HttpServletRequest;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Hız sınırlamada kullanılan istemci IP'sini belirler (güvenlik denetimi Y-2).
 *
 * <p>İstemcinin gönderdiği {@code X-Forwarded-For}/{@code X-Real-IP} gibi yönlendirme başlıkları
 * HİÇBİR ZAMAN dikkate alınmaz. BFF, gerçek istemci IP'sini {@value #CLIENT_IP_HEADER} başlığıyla
 * iletir; bu başlık yalnızca aynı istekte geçerli {@code X-Internal-Service-Key} (INTERNAL_SERVICE_KEY)
 * varsa kabul edilir. Aksi halde TCP bağlantısının uzak adresi kullanılır.
 */
@Component
public class ClientIpResolver {

    public static final String CLIENT_IP_HEADER = "X-SSP-Client-IP";
    public static final String INTERNAL_KEY_HEADER = "X-Internal-Service-Key";

    private static final Pattern IPV4 = Pattern.compile("^(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)(\\.(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)){3}$");
    private static final Pattern IPV6 = Pattern.compile("^[0-9A-Fa-f:.]{2,45}$");

    private final byte[] internalKey;

    public ClientIpResolver(@Value("${app.security.internal-service-key:}") String internalServiceKey) {
        this.internalKey = internalServiceKey == null || internalServiceKey.isBlank()
                ? null
                : internalServiceKey.getBytes(StandardCharsets.UTF_8);
    }

    public String resolve(HttpServletRequest request) {
        String forwarded = request.getHeader(CLIENT_IP_HEADER);
        if (forwarded != null && isTrustedCaller(request.getHeader(INTERNAL_KEY_HEADER))) {
            String normalized = normalizeIpLiteral(forwarded.trim());
            if (normalized != null) {
                return normalized;
            }
        }
        return request.getRemoteAddr();
    }

    /** Sabit zamanlı karşılaştırma; anahtar yapılandırılmamışsa hiçbir çağıran güvenilir değildir. */
    public boolean isTrustedCaller(String providedKey) {
        return internalKey != null && providedKey != null && !providedKey.isEmpty()
                && MessageDigest.isEqual(internalKey, providedKey.getBytes(StandardCharsets.UTF_8));
    }

    /** Yalnızca IP literal'lerini kabul eder (DNS sorgusu yapılmaz); geçersizse null. */
    static String normalizeIpLiteral(String value) {
        if (value.isEmpty()) {
            return null;
        }
        boolean v4 = IPV4.matcher(value).matches();
        boolean v6 = !v4 && value.indexOf(':') >= 0 && IPV6.matcher(value).matches();
        if (!v4 && !v6) {
            return null;
        }
        try {
            // Desen yalnızca rakam/hex/nokta/iki nokta içerdiği için getByName ad çözümlemesi yapmaz.
            return InetAddress.getByName(value).getHostAddress();
        } catch (UnknownHostException ex) {
            return null;
        }
    }
}
