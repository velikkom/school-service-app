package com.okulservisi.backend.auth.entity;

import com.okulservisi.backend.common.entity.BaseAuditable;
import com.okulservisi.backend.user.entity.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * {@code refresh_token} tablosu. Token'ın kendisi hiçbir zaman saklanmaz/loglanmaz — sadece
 * SHA-256 hash'i ({@code tokenHash}) DB'ye yazılır (bkz. docs/SECURITY.md).
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "refresh_token")
public class RefreshToken extends BaseAuditable {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(name = "token_hash", nullable = false)
    private String tokenHash;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    /** Oturum (rotasyon zinciri) kimliği; access token'daki {@code sid} talebi (güvenlik denetimi D-5). */
    @Column(name = "family_id", nullable = false)
    private java.util.UUID familyId;

    /** Bu token yenilenip yerine yenisi üretildiği an (null: hâlâ zincirin güncel token'ı). */
    @Column(name = "rotated_at")
    private Instant rotatedAt;

    /** "Beni hatırla" kararı rotasyonda korunur (çerez kalıcılığı için). */
    @Column(name = "remember_me", nullable = false)
    private boolean rememberMe;

    public boolean isActive(Instant now) {
        return revokedAt == null && expiresAt.isAfter(now);
    }
}
