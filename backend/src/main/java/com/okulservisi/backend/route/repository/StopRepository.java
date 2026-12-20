package com.okulservisi.backend.route.repository;
import com.okulservisi.backend.route.entity.RouteDirection;
import com.okulservisi.backend.route.entity.Stop;
import com.okulservisi.backend.route.entity.StopKind;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface StopRepository extends JpaRepository<Stop, Long> {

    List<Stop> findByRouteIdOrderBySequenceNoAsc(Long routeId);

    Optional<Stop> findByIdAndRouteId(Long id, Long routeId);

    boolean existsByRouteIdAndSequenceNo(Long routeId, Integer sequenceNo);

    /** 2026-11-18 (docs/API.md §25): bir yöndeki AKTİF güzergâhların durakları (veli durak seçim listesi). */
    @Query("select s from Stop s join fetch s.route r where r.active = true and r.direction = :direction "
            + "and s.kind = :kind order by r.name asc, s.sequenceNo asc")
    List<Stop> findOnActiveRoutesByDirectionAndKind(@Param("direction") RouteDirection direction,
            @Param("kind") StopKind kind);

    /** V20: bir güzergâhta verilen adres özetine ait ev durağı (kardeşler aynı durağı paylaşır). */
    Optional<Stop> findByRouteIdAndKindAndAddressKey(Long routeId, StopKind kind, String addressKey);

    /** V20: yeni ev durağı sona eklenir; saat önerisi için güzergâhın son durağı. */
    Optional<Stop> findFirstByRouteIdOrderBySequenceNoDesc(Long routeId);

    /** V24: bir adrese ait konumsuz ev durakları (tüm güzergâhlarda) — öğrenci konumu bunlara kopyalanır. */
    List<Stop> findByKindAndAddressKeyAndLatitudeIsNull(StopKind kind, String addressKey);

    /** V24 otomatik atama önerisi: verilen güzergâhların KONUMLU durakları (güzergâh ile). */
    @Query("select s from Stop s join fetch s.route r where r.id in :routeIds and s.latitude is not null "
            + "and s.longitude is not null order by r.id asc, s.sequenceNo asc")
    List<Stop> findLocatedByRouteIds(@Param("routeIds") java.util.Collection<Long> routeIds);

    @Query("select s from Stop s join fetch s.route where s.id = :id")
    Optional<Stop> findWithRouteById(@Param("id") Long id);
}
