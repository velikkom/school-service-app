package com.okulservisi.backend.school.mapper;

import com.okulservisi.backend.school.dto.response.SchoolResponse;
import com.okulservisi.backend.school.dto.request.SchoolUpdateRequest;
import com.okulservisi.backend.school.entity.School;
import org.mapstruct.BeanMapping;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingTarget;
import org.mapstruct.NullValuePropertyMappingStrategy;

@Mapper(componentModel = "spring")
public interface SchoolMapper {

    @Mapping(target = "isActive", source = "active")
    @Mapping(target = "latitude", expression = "java(SchoolMapper.toDouble(school.getLatitude()))")
    @Mapping(target = "longitude", expression = "java(SchoolMapper.toDouble(school.getLongitude()))")
    SchoolResponse toResponse(School school);

    static Double toDouble(java.math.BigDecimal v) {
        return v == null ? null : v.doubleValue();
    }

    /**
     * Kısmi güncelleme: null alanlar dokunulmadan bırakılır. {@code name} KASITLI OLARAK hariç
     * tutulur — benzersizlik kontrolü domain'e özgü mantıktır, SchoolService.update() içinde elle
     * (mapper çağrısından ÖNCE) yapılır (VehicleMapper'ın {@code plate} ile aynı deseni). Konum (V23) de
     * çift/temizleme kuralı nedeniyle serviste elle uygulanır.
     */
    @BeanMapping(nullValuePropertyMappingStrategy = NullValuePropertyMappingStrategy.IGNORE)
    @Mapping(target = "name", ignore = true)
    @Mapping(target = "active", source = "isActive")
    @Mapping(target = "latitude", ignore = true)
    @Mapping(target = "longitude", ignore = true)
    void updateFromRequest(@MappingTarget School school, SchoolUpdateRequest request);
}
