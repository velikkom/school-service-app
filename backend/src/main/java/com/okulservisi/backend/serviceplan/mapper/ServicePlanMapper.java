package com.okulservisi.backend.serviceplan.mapper;

import com.okulservisi.backend.serviceplan.dto.response.ServicePlanResponse;
import com.okulservisi.backend.serviceplan.entity.ServicePlan;
import com.okulservisi.backend.serviceplan.entity.Weekdays;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

/** İlişkiler (güzergâh, araç, şoför/hostes kullanıcıları) yüklenmiş olmalıdır ({@code open-in-view: false}). */
@Mapper(componentModel = "spring", imports = Weekdays.class)
public interface ServicePlanMapper {

    @Mapping(target = "routeId", expression = "java(plan.getRoute().getId())")
    @Mapping(target = "routeName", expression = "java(plan.getRoute().getName())")
    @Mapping(target = "direction", expression = "java(plan.getRoute().getDirection())")
    @Mapping(target = "targetTime", expression = "java(plan.getRoute().getTargetTime())")
    @Mapping(target = "vehicleId", expression = "java(plan.getVehicle().getId())")
    @Mapping(target = "vehiclePlate", expression = "java(plan.getVehicle().getPlate())")
    @Mapping(target = "driverId", expression = "java(plan.getDriver().getId())")
    @Mapping(target = "driverFullName", expression = "java(plan.getDriver().getUser().getFullName())")
    @Mapping(target = "hostessId", expression = "java(plan.getHostess() == null ? null : plan.getHostess().getId())")
    @Mapping(target = "hostessFullName",
            expression = "java(plan.getHostess() == null ? null : plan.getHostess().getUser().getFullName())")
    @Mapping(target = "weekdays", expression = "java(Weekdays.toList(plan.weekdayMask()))")
    ServicePlanResponse toResponse(ServicePlan plan);
}
