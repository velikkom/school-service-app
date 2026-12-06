package com.okulservisi.backend.auth.repository;
import com.okulservisi.backend.auth.entity.RefreshToken;

import java.time.Instant;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface RefreshTokenRepository extends JpaRepository<RefreshToken, Long> {

    Optional<RefreshToken> findByTokenHash(String tokenHash);

    /** Rotasyon sırasında aynı token'ın eşzamanlı iki kez yenilenmesini engellemek için satır kilidi. */
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("select rt from RefreshToken rt join fetch rt.user where rt.tokenHash = :tokenHash")
    Optional<RefreshToken> findByTokenHashForUpdate(@Param("tokenHash") String tokenHash);

    @Modifying
    @Query("update RefreshToken rt set rt.revokedAt = :now where rt.familyId = :familyId and rt.revokedAt is null")
    int revokeFamily(@Param("familyId") java.util.UUID familyId, @Param("now") Instant now);

    /** Oturum hâlâ açık mı: ailede iptal edilmemiş ve süresi dolmamış bir token var mı? */
    @Query("select count(rt) > 0 from RefreshToken rt where rt.familyId = :familyId and rt.user.id = :userId"
            + " and rt.revokedAt is null and rt.expiresAt > :now")
    boolean isSessionActive(@Param("familyId") java.util.UUID familyId, @Param("userId") Long userId,
            @Param("now") Instant now);

    @Modifying
    @Query("update RefreshToken rt set rt.revokedAt = :now where rt.user.id = :userId and rt.revokedAt is null")
    int revokeAllActiveForUser(@Param("userId") Long userId, @Param("now") Instant now);

    @Modifying
    @Query("update RefreshToken rt set rt.revokedAt = :now where rt.tokenHash = :tokenHash and rt.revokedAt is null")
    int revokeByTokenHash(@Param("tokenHash") String tokenHash, @Param("now") Instant now);
}
