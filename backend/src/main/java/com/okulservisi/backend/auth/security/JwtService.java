package com.okulservisi.backend.auth.security;

import com.okulservisi.backend.user.entity.Role;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** Access token (JWT) üretimi/doğrulaması. jjwt 0.12.6 API'si kullanılır. */
@Service
@RequiredArgsConstructor
public class JwtService {

    private static final String CLAIM_ROLE = "role";
    private static final String CLAIM_EMAIL = "email";
    private static final String CLAIM_SESSION_ID = "sid";
    private static final String CLAIM_TOKEN_VERSION = "ver";

    private final JwtProperties jwtProperties;

    private javax.crypto.SecretKey signingKey() {
        return Keys.hmacShaKeyFor(jwtProperties.resolveKeyBytes());
    }

    /**
     * Oturuma bağlı access token (uygulamanın ürettiği tek tür): {@code sid} refresh token ailesini,
     * {@code ver} kullanıcının token sürümünü taşır. Logout {@code sid}'i, parola/rol değişikliği
     * {@code ver}'i geçersiz kılar (güvenlik denetimi D-5).
     */
    public String generateAccessToken(Long userId, String email, Role role, UUID sessionId, int tokenVersion) {
        Instant now = Instant.now();
        Instant expiry = now.plus(jwtProperties.getAccessTokenTtlMinutes(), ChronoUnit.MINUTES);
        var builder = Jwts.builder()
                .id(UUID.randomUUID().toString())
                .subject(String.valueOf(userId))
                .claim(CLAIM_EMAIL, email)
                .claim(CLAIM_ROLE, role.name())
                .claim(CLAIM_TOKEN_VERSION, tokenVersion)
                .issuedAt(Date.from(now))
                .expiration(Date.from(expiry));
        if (sessionId != null) {
            builder.claim(CLAIM_SESSION_ID, sessionId.toString());
        }
        return builder.signWith(signingKey()).compact();
    }

    /**
     * Oturumsuz access token: yalnızca entegrasyon testlerinin doğrudan token üretmesi için. {@code ver}
     * talebi 0'dır; kullanıcının parolası/rolü bir kez değiştiğinde bu token'lar da geçersiz olur.
     */
    public String generateAccessToken(Long userId, String email, Role role) {
        return generateAccessToken(userId, email, role, null, 0);
    }

    /** @return token'daki oturum kimliği (yoksa boş) */
    public java.util.Optional<UUID> extractSessionId(Claims claims) {
        String sid = claims.get(CLAIM_SESSION_ID, String.class);
        if (sid == null) {
            return java.util.Optional.empty();
        }
        try {
            return java.util.Optional.of(UUID.fromString(sid));
        } catch (IllegalArgumentException ex) {
            return java.util.Optional.empty();
        }
    }

    /** @return token sürümü; talep yoksa 0 */
    public int extractTokenVersion(Claims claims) {
        Integer ver = claims.get(CLAIM_TOKEN_VERSION, Integer.class);
        return ver == null ? 0 : ver;
    }

    public long getAccessTokenTtlSeconds() {
        return jwtProperties.getAccessTokenTtlMinutes() * 60;
    }

    /** @return geçerliyse claims; süresi dolmuş/imzası geçersizse boş. */
    public java.util.Optional<Claims> parseClaims(String token) {
        try {
            Claims claims = Jwts.parser()
                    .verifyWith(signingKey())
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();
            return java.util.Optional.of(claims);
        } catch (JwtException | IllegalArgumentException ex) {
            return java.util.Optional.empty();
        }
    }

    public Long extractUserId(Claims claims) {
        return Long.valueOf(claims.getSubject());
    }

    public Role extractRole(Claims claims) {
        return Role.valueOf(claims.get(CLAIM_ROLE, String.class));
    }
}
