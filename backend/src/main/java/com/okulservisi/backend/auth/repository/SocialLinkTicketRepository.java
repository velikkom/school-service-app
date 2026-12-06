package com.okulservisi.backend.auth.repository;

import com.okulservisi.backend.auth.entity.SocialLinkTicket;
import java.time.Instant;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SocialLinkTicketRepository extends JpaRepository<SocialLinkTicket, Long> {

    @Query("select t from SocialLinkTicket t join fetch t.user where t.ticketHash = :ticketHash")
    Optional<SocialLinkTicket> findByTicketHash(@Param("ticketHash") String ticketHash);

    /** Atomik tek kullanım: eşzamanlı iki istekten yalnızca biri 1 satır günceller. */
    @Modifying
    @Query("update SocialLinkTicket t set t.usedAt = :now where t.id = :id and t.usedAt is null and t.expiresAt > :now")
    int claim(@Param("id") Long id, @Param("now") Instant now);
}
