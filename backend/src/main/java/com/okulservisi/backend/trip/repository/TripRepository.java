package com.okulservisi.backend.trip.repository;

import com.okulservisi.backend.route.entity.RouteDirection;
import com.okulservisi.backend.trip.entity.Trip;
import com.okulservisi.backend.trip.entity.TripStatus;
import java.time.LocalDate;
import java.util.List;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

/**
 * NOT (Faz F): {@code JpaSpecificationExecutor}, iki {@code existsBy...} metodu ve (takip turu)
 * {@code findFirstByDriverIdAndStatusNotOrderByBusinessDateDescIdDesc} Backend Agent tarafından
 * EKLENDİ (Entity/Repository'nin geri kalanı değiştirilmedi) — docs/API.md "9. Sefer" liste/filtre +
 * çakışma ön-kontrolü (AssignmentService.assertNoOverlap deseniyle tutarlı, uq_trip_vehicle_date_direction
 * / uq_trip_driver_date_direction kısıtlarını DataIntegrityViolation olarak değil, anlamlı bir 409
 * ConflictException olarak yakalamak için) ve {@code GET /api/vehicles/mine} (bkz. VehicleService) bu
 * olmadan uygulanamazdı.
 */
public interface TripRepository extends JpaRepository<Trip, Long>, JpaSpecificationExecutor<Trip> {

    List<Trip> findByDriverIdAndBusinessDate(Long driverId, LocalDate businessDate);

    List<Trip> findByHostessIdAndBusinessDate(Long hostessId, LocalDate businessDate);

    boolean existsByVehicleIdAndBusinessDateAndDirection(Long vehicleId, LocalDate businessDate, RouteDirection direction);

    boolean existsByDriverIdAndBusinessDateAndDirection(Long driverId, LocalDate businessDate, RouteDirection direction);

    /** 2026-11-18: hostes çakışması (DB kısıtı yok — SERIALIZABLE transaction içinde ön-kontrol). */
    boolean existsByHostessIdAndBusinessDateAndDirection(Long hostessId, LocalDate businessDate, RouteDirection direction);

    /** 2026-11-18: sefer düzenleme — seferin KENDİSİ hariç çakışma kontrolleri. */
    boolean existsByVehicleIdAndBusinessDateAndDirectionAndIdNot(Long vehicleId, LocalDate businessDate,
            RouteDirection direction, Long id);

    boolean existsByDriverIdAndBusinessDateAndDirectionAndIdNot(Long driverId, LocalDate businessDate,
            RouteDirection direction, Long id);

    boolean existsByHostessIdAndBusinessDateAndDirectionAndIdNot(Long hostessId, LocalDate businessDate,
            RouteDirection direction, Long id);

    /**
     * 2026-11-18: durum geçişi/düzenleme/iptal için seferin satırını {@code SELECT ... FOR UPDATE} ile
     * kilitler. Kilit sırası her zaman: önce sefer satırı, sonra çakışma sorguları/bağlı tablolar —
     * eşzamanlı "başlat" ve "düzenle" istekleri bu satırda sıraya girer, ikinci istek birincinin
     * commit ettiği GÜNCEL durumu görür (bkz. TripServiceImpl).
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from Trip t where t.id = :id")
    Optional<Trip> findByIdForUpdate(@Param("id") Long id);

    /** Görüntüleme alanları (plaka, güzergâh adı, personel adı) için ilişkileri tek sorguda yükler. */
    @Override
    @EntityGraph(attributePaths = {"route", "vehicle", "driver", "driver.user", "hostess", "hostess.user"})
    Optional<Trip> findById(Long id);

    @Override
    @EntityGraph(attributePaths = {"route", "vehicle", "driver", "driver.user", "hostess", "hostess.user"})
    Page<Trip> findAll(Specification<Trip> spec, Pageable pageable);

    @Override
    @EntityGraph(attributePaths = {"route", "vehicle", "driver", "driver.user", "hostess", "hostess.user"})
    List<Trip> findAll(Specification<Trip> spec, Sort sort);

    /** {@code GET /api/students/{id}/daily-service}: bir güzergâh+yön+tarih için sefer (en fazla bir tane beklenir). */
    @EntityGraph(attributePaths = {"route", "vehicle", "driver", "driver.user", "hostess", "hostess.user"})
    List<Trip> findByRouteIdAndDirectionAndBusinessDate(Long routeId, RouteDirection direction, LocalDate businessDate);

    /**
     * {@code GET /api/vehicles/mine} için: bu şoförün İPTAL EDİLMEMİŞ en güncel seferi (businessDate
     * DESC, eşitlikte id DESC) — "aktif atandığı araç" bu seferin aracı olarak tanımlanır (bkz.
     * VehicleService.getActiveVehicleForDriver javadoc'u, gerekçe orada).
     */
    Optional<Trip> findFirstByDriverIdAndStatusNotOrderByBusinessDateDescIdDesc(Long driverId, TripStatus excludedStatus);

    /**
     * NOT (Faz H — Reports): {@code GET /api/reports/operations/daily-summary?date=} için EKLENDİ —
     * belirtilen {@code businessDate} için toplam sefer sayısı ve durum bazında dağılım.
     */
    long countByBusinessDate(LocalDate businessDate);

    long countByBusinessDateAndStatus(LocalDate businessDate, TripStatus status);

    /** §28 zamanlanmış bildirimler (personel hatırlatması / geç başlama): bir günün belirli durumdaki seferleri. */
    @EntityGraph(attributePaths = {"route", "vehicle", "driver", "driver.user", "hostess", "hostess.user"})
    List<Trip> findByBusinessDateAndStatus(LocalDate businessDate, TripStatus status);

    /** §28 GPS kaybı kontrolü: belirli durumdaki tüm seferler (pratikte yalnız IN_PROGRESS). */
    @EntityGraph(attributePaths = {"route", "vehicle", "driver", "driver.user", "hostess", "hostess.user"})
    List<Trip> findByStatus(TripStatus status);

    /** V22 çakışma denetimi: o günün iptal edilmemiş seferleri (araç/şoför/hostes/güzergâh ile). */
    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = {"vehicle", "driver", "hostess", "route"})
    List<Trip> findByBusinessDateAndStatusNot(LocalDate businessDate, TripStatus status);

    /**
     * V24 otomatik atama önerisi: her güzergâhın EN SON seferindeki (businessDate DESC, eşitlikte id DESC; durum
     * fark etmez) aracın kapasitesi. Satır: {@code [routeId (Long), capacity (Integer)]}; seferi olmayan güzergâh
     * satır üretmez.
     */
    @Query("select t.route.id, v.capacity from Trip t join t.vehicle v where t.route.id in :routeIds "
            + "and not exists (select t2.id from Trip t2 where t2.route = t.route "
            + "and (t2.businessDate > t.businessDate or (t2.businessDate = t.businessDate and t2.id > t.id)))")
    List<Object[]> findLatestVehicleCapacityByRouteIds(@Param("routeIds") java.util.Collection<Long> routeIds);

    // ---------------------------------------------------------------- §33 servis planı (V29)

    /** §33 üretim çakışma denetimi: bir tarih aralığının iptal edilmemiş seferleri (tek sorgu, N+1 yok). */
    @EntityGraph(attributePaths = {"vehicle", "driver", "hostess", "route"})
    List<Trip> findByBusinessDateBetweenAndStatusNot(LocalDate from, LocalDate to, TripStatus status);

    /** §33 aylık takvim: ayın tüm seferleri (görüntüleme alanlarıyla). */
    @EntityGraph(attributePaths = {"route", "vehicle", "driver", "driver.user", "hostess", "hostess.user"})
    List<Trip> findByBusinessDateBetween(LocalDate from, LocalDate to);

    /** §33 üretim: planlara bağlı (iptal dahil) seferlerin {@code [servicePlanId, businessDate]} çiftleri. */
    @Query("select t.servicePlanId, t.businessDate from Trip t where t.servicePlanId in :planIds "
            + "and t.businessDate between :from and :to")
    List<Object[]> findPlanDays(@Param("planIds") java.util.Collection<Long> planIds, @Param("from") LocalDate from,
            @Param("to") LocalDate to);

    /** §33: plan dışı (servicePlanId NULL), iptal edilmemiş seferlerin {@code [routeId, businessDate]} çiftleri. */
    @Query("select t.route.id, t.businessDate from Trip t where t.servicePlanId is null and t.status <> :cancelled "
            + "and t.route.id in :routeIds and t.businessDate between :from and :to")
    List<Object[]> findManualRouteDays(@Param("routeIds") java.util.Collection<Long> routeIds,
            @Param("from") LocalDate from, @Param("to") LocalDate to, @Param("cancelled") TripStatus cancelled);

    /** §33 plan güncelleme/silme: plana bağlı, bir tarihten itibaren PLANNED seferlerin id'leri. */
    @Query("select t.id from Trip t where t.servicePlanId = :planId and t.businessDate >= :from "
            + "and t.status = com.okulservisi.backend.trip.entity.TripStatus.PLANNED")
    List<Long> findPlannedIdsByPlanFrom(@Param("planId") Long planId, @Param("from") LocalDate from);

    /** §33 tatil: verilen günlerdeki plandan üretilmiş PLANNED seferlerin id'leri. */
    @Query("select t.id from Trip t where t.servicePlanId is not null and t.businessDate in :dates "
            + "and t.status = com.okulservisi.backend.trip.entity.TripStatus.PLANNED")
    List<Long> findPlannedPlanTripIdsOn(@Param("dates") java.util.Collection<LocalDate> dates);

    /** §33: plana bağlı, iptal edilmemiş sefer var mı (tek gün oluşturma). */
    boolean existsByServicePlanIdAndBusinessDateAndStatusNot(Long servicePlanId, LocalDate businessDate,
            TripStatus status);

    /**
     * §33: birden çok seferi id sırasıyla {@code SELECT ... FOR UPDATE} ile kilitler (kilit sırası sabit — kilitlenme
     * yok). Dış birleşimli entity graph FOR UPDATE ile kullanılamadığından ilişkiler gerektiğinde yüklenir.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from Trip t where t.id in :ids order by t.id")
    List<Trip> findAllByIdForUpdate(@Param("ids") java.util.Collection<Long> ids);

    /**
     * §33 "Sefer kaldırma": bağlı kaydı (veli bildirimi, operasyon kaydı, yoklama, yoklama düzeltme talebi, konum)
     * olan seferlerin id'leri — bunlar silinmez, iptal edilir.
     */
    @Query(value = "SELECT t.id FROM trip t WHERE t.id IN (:ids) AND ("
            + "EXISTS (SELECT 1 FROM trip_absence_notice x WHERE x.trip_id = t.id) "
            + "OR EXISTS (SELECT 1 FROM trip_incident x WHERE x.trip_id = t.id) "
            + "OR EXISTS (SELECT 1 FROM attendance_event x WHERE x.trip_id = t.id) "
            + "OR EXISTS (SELECT 1 FROM attendance_correction_request x WHERE x.trip_id = t.id) "
            + "OR EXISTS (SELECT 1 FROM vehicle_location x WHERE x.trip_id = t.id))", nativeQuery = true)
    List<Long> findIdsWithDependents(@Param("ids") java.util.Collection<Long> ids);
}
