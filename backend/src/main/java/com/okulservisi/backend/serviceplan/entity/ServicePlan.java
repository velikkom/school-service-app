package com.okulservisi.backend.serviceplan.entity;

import com.okulservisi.backend.common.entity.BaseAuditable;
import com.okulservisi.backend.driver.entity.Driver;
import com.okulservisi.backend.hostess.entity.Hostess;
import com.okulservisi.backend.route.entity.Route;
import com.okulservisi.backend.vehicle.entity.Vehicle;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.LocalDate;
import java.time.LocalTime;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * {@code service_plan} (V29, docs/API.md §33): güzergâh başına kalıcı servis planı; seferler bundan üretilir.
 * {@code weekdays} bit maskesi: bit 0 = Pazartesi … bit 6 = Pazar (bkz. {@link Weekdays}).
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "service_plan")
public class ServicePlan extends BaseAuditable {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "route_id", nullable = false)
    private Route route;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "vehicle_id", nullable = false)
    private Vehicle vehicle;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "driver_id", nullable = false)
    private Driver driver;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "hostess_id")
    private Hostess hostess;

    @Column(name = "planned_start_time")
    private LocalTime plannedStartTime;

    @Column(name = "weekdays", nullable = false)
    private Short weekdays;

    @Column(name = "valid_from", nullable = false)
    private LocalDate validFrom;

    @Column(name = "valid_to")
    private LocalDate validTo;

    @Version
    @Column(name = "version", nullable = false)
    private Integer version;

    public int weekdayMask() {
        return weekdays == null ? 0 : weekdays;
    }

    /** Plan bu tarihte geçerli mi (tarih aralığı). */
    public boolean validOn(LocalDate date) {
        return !date.isBefore(validFrom) && (validTo == null || !date.isAfter(validTo));
    }

    /** Plan bu tarihte sefer öngörüyor mu (tarih aralığı + hafta günü; tatil ve güzergâh durumu hariç). */
    public boolean runsOn(LocalDate date) {
        return validOn(date) && Weekdays.contains(weekdayMask(), date.getDayOfWeek());
    }
}
