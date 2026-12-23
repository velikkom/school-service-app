package com.okulservisi.backend.serviceplan.repository;

import com.okulservisi.backend.serviceplan.entity.ServicePlan;
import jakarta.persistence.LockModeType;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ServicePlanRepository extends JpaRepository<ServicePlan, Long> {

    @Override
    @EntityGraph(attributePaths = {"route", "vehicle", "driver", "driver.user", "hostess", "hostess.user"})
    Optional<ServicePlan> findById(Long id);

    /** Plan satırını kilitler (plan güncelleme/silme; kilit sırası: önce plan, sonra seferleri). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from ServicePlan p where p.id = :id")
    Optional<ServicePlan> findByIdForUpdate(@Param("id") Long id);

    @EntityGraph(attributePaths = {"route", "vehicle", "driver", "driver.user", "hostess", "hostess.user"})
    @Query("select p from ServicePlan p")
    List<ServicePlan> findAllWithRelations();

    /** Tarih aralığı {@code [from, to]} ile kesişen planlar (ilişkileriyle, tek sorgu). */
    @EntityGraph(attributePaths = {"route", "vehicle", "driver", "driver.user", "hostess", "hostess.user"})
    @Query("select p from ServicePlan p where p.validFrom <= :to and (p.validTo is null or p.validTo >= :from)")
    List<ServicePlan> findOverlapping(@Param("from") LocalDate from, @Param("to") LocalDate to);
}
