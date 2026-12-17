package com.okulservisi.backend.route.mapper;

import com.okulservisi.backend.route.dto.response.RouteResponse;
import com.okulservisi.backend.route.dto.request.RouteUpdateRequest;
import com.okulservisi.backend.route.entity.Route;
import com.okulservisi.backend.school.entity.School;
import org.mapstruct.BeanMapping;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingTarget;
import org.mapstruct.NullValuePropertyMappingStrategy;

@Mapper(componentModel = "spring")
public interface RouteMapper {

    /** V23: okul LAZY'dir; çağıran ya okulu fetch-join ile yüklemiş (RouteRepository entity graph) ya da
     * transaction içinde olmalıdır. */
    default RouteResponse toResponse(Route route) {
        if (route == null) {
            return null;
        }
        School school = route.getSchool();
        return new RouteResponse(route.getId(), route.getName(), route.getDirection(), route.isActive(),
                route.getTargetTime(),
                school == null ? null : school.getId(),
                school == null ? null : school.getName(),
                school == null ? null : toDouble(school.getLatitude()),
                school == null ? null : toDouble(school.getLongitude()));
    }

    static Double toDouble(java.math.BigDecimal v) {
        return v == null ? null : v.doubleValue();
    }

    /** Kısmi güncelleme: null alanlar dokunulmadan bırakılır. Okul (V23) serviste elle uygulanır. */
    @BeanMapping(nullValuePropertyMappingStrategy = NullValuePropertyMappingStrategy.IGNORE)
    @Mapping(target = "active", source = "isActive")
    @Mapping(target = "school", ignore = true)
    void updateFromRequest(@MappingTarget Route route, RouteUpdateRequest request);
}
