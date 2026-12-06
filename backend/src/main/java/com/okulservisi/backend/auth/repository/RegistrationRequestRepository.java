package com.okulservisi.backend.auth.repository;
import com.okulservisi.backend.auth.entity.RegistrationRequest;
import com.okulservisi.backend.auth.entity.RegistrationRequestStatus;

import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface RegistrationRequestRepository extends JpaRepository<RegistrationRequest, Long> {

    @Query("select r from RegistrationRequest r where lower(r.email) = lower(:email) and r.status in :statuses "
            + "order by r.id desc")
    List<RegistrationRequest> findByEmailIgnoreCaseAndStatusIn(@Param("email") String email,
            @Param("statuses") List<RegistrationRequestStatus> statuses);

    /**
     * Aynı e-posta için kayıt talebi işlemlerini transaction boyunca sıralar (eşzamanlı iki istek ikinci
     * bir açık talep oluşturamaz; ayrıca uq_registration_request_open_email kısıtı vardır).
     */
    @Query(value = "select 1 from (select pg_advisory_xact_lock(hashtext(lower(:email)))) l", nativeQuery = true)
    Integer lockEmail(@Param("email") String email);

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from RegistrationRequest r where r.id = :id")
    java.util.Optional<RegistrationRequest> findByIdForUpdate(@Param("id") Long id);

    Page<RegistrationRequest> findByStatus(RegistrationRequestStatus status, Pageable pageable);
}
