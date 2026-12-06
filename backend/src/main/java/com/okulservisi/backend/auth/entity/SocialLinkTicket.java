package com.okulservisi.backend.auth.entity;

import com.okulservisi.backend.common.entity.BaseAuditable;
import com.okulservisi.backend.user.entity.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Sosyal hesap bağlama bileti (güvenlik denetimi O-3). Sağlayıcı kimliği yalnızca INTERNAL_SERVICE_KEY ile
 * doğrulanan BFF OAuth akışından gelir; bilet kısa ömürlü, tek kullanımlıktır ve bağlanacağı kullanıcıya
 * (aynı e-postalı aktif hesap) bağlıdır. Ham bilet saklanmaz, yalnızca SHA-256 özeti tutulur.
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "social_link_ticket")
public class SocialLinkTicket extends BaseAuditable {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "ticket_hash", nullable = false)
    private String ticketHash;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Enumerated(EnumType.STRING)
    @Column(name = "provider", nullable = false)
    private OAuthProvider provider;

    @Column(name = "provider_user_id", nullable = false)
    private String providerUserId;

    @Column(name = "email")
    private String email;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "used_at")
    private Instant usedAt;
}
