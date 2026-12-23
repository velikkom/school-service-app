package com.okulservisi.backend.contract.repository;
import com.okulservisi.backend.contract.entity.Contract;
import com.okulservisi.backend.contract.entity.ContractStatus;

import java.time.LocalDate;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * NOT (Faz G): {@code JpaSpecificationExecutor} ve {@link #findActiveForPeriod} Backend Agent
 * tarafından EKLENDİ (Faz F'teki {@code TripRepository} takip turuyla aynı desen — entity/repository'nin
 * geri kalanı değiştirilmedi). {@code findActiveForPeriod}, {@code BillingService.run}'ın belirli bir
 * {@code period} için GEÇERLİ ACTIVE sözleşmeleri bulması için gerekir.
 */
public interface ContractRepository extends JpaRepository<Contract, Long>, JpaSpecificationExecutor<Contract> {

    List<Contract> findByStudentId(Long studentId);

    /**
     * EKLENDİ (2026-10-25, veli öz-kayıt): {@code EnrollmentService}'in "tekrar-kayıt" engeli
     * (docs/API.md §19) için — bu veliye aktif bağlı ({@code ParentStudentLink.active=true})
     * öğrencilerden herhangi birinin {@code PENDING_APPROVAL}/{@code ACTIVE} durumda bir sözleşmesi
     * var mı kontrolü.
     */
    boolean existsByStudentIdInAndStatusIn(List<Long> studentIds, List<ContractStatus> statuses);

    /**
     * Aynı öğrenci için tarih aralığı çakışan ACTIVE sözleşme kontrolü (overlap).
     *
     * <p>{@code :endDate} NULL olabilir (süresiz sözleşme = üst sınır yok); sorgu bunu kendisi ele alır:
     * her iki taraf da {@code coalesce(..., 9999-12-31)} ile korunur
     * ({@code StudentRouteAssignmentRepository.findOverlapping} ile aynı null-safe desen). Böylece
     * çağıranın "sonsuz" sentinel geçirmesi gerekmez (Sprint 13 B1).
     */
    @Query("select c from Contract c where c.student.id = :studentId and c.status = 'ACTIVE' "
            + "and c.id <> :excludingId "
            + "and c.startDate <= coalesce(:endDate, {d '9999-12-31'}) "
            + "and :startDate <= coalesce(c.endDate, {d '9999-12-31'})")
    List<Contract> findOverlappingActive(
            @Param("studentId") Long studentId,
            @Param("startDate") LocalDate startDate,
            @Param("endDate") LocalDate endDate,
            @Param("excludingId") Long excludingId);

    /**
     * {@code BillingService.run} için: verilen dönemi (ayın ilk/son günü) KAPSAYAN her ACTIVE
     * sözleşme (docs/API.md "12. Aylık ücret/tahakkuk": {@code start_date<=period_sonu AND
     * (end_date IS NULL OR end_date>=period_başı)}).
     */
    @Query("select c from Contract c where c.status = 'ACTIVE' "
            + "and c.startDate <= :periodEnd and (c.endDate is null or c.endDate >= :periodStart)")
    List<Contract> findActiveForPeriod(
            @Param("periodStart") LocalDate periodStart,
            @Param("periodEnd") LocalDate periodEnd);
}
