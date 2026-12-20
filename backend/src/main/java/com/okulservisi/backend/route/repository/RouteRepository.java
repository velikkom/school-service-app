package com.okulservisi.backend.route.repository;
import com.okulservisi.backend.route.entity.Route;

import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface RouteRepository extends JpaRepository<Route, Long>, JpaSpecificationExecutor<Route> {

    /** V23: RouteResponse okul alanlarını taşır; open-in-view kapalı olduğundan okul birlikte yüklenir. */
    @Override
    @EntityGraph(attributePaths = "school")
    Optional<Route> findById(Long id);

    /** V23: liste yanıtı (RouteController) transaction dışında map'lenir — okul birlikte yüklenir. */
    @Override
    @EntityGraph(attributePaths = "school")
    Page<Route> findAll(Specification<Route> spec, Pageable pageable);

    /** V24 otomatik atama önerisi: bir yöndeki aktif güzergâhlar (okul ile). */
    @EntityGraph(attributePaths = "school")
    java.util.List<Route> findByActiveTrueAndDirectionOrderByNameAsc(com.okulservisi.backend.route.entity.RouteDirection direction);
}
