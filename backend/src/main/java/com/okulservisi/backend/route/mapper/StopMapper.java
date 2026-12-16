package com.okulservisi.backend.route.mapper;

import com.okulservisi.backend.route.dto.response.StopResponse;
import com.okulservisi.backend.route.dto.response.StopResponse.StopStudentResponse;
import com.okulservisi.backend.route.entity.Stop;
import java.util.List;
import org.mapstruct.Mapper;

@Mapper(componentModel = "spring")
public interface StopMapper {

    default StopResponse toResponse(Stop stop) {
        return toResponse(stop, List.of());
    }

    default StopResponse toResponse(Stop stop, List<StopStudentResponse> students) {
        return new StopResponse(stop.getId(), stop.getRoute().getId(), stop.getName(), stop.getSequenceNo(),
                stop.getPlannedTime(), stop.getKind(), stop.getAddressText(), students,
                toDouble(stop.getLatitude()), toDouble(stop.getLongitude()), stop.getNote());
    }

    static Double toDouble(java.math.BigDecimal v) {
        return v == null ? null : v.doubleValue();
    }
}
