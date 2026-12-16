package com.okulservisi.backend.vehicle.entity;

import com.okulservisi.backend.common.entity.BaseAuditable;
import com.okulservisi.backend.driver.entity.Driver;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** {@code vehicle} tablosu. Plaka normalize edilmiş (büyük harf, boşluksuz) halde benzersizdir. */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "vehicle")
public class Vehicle extends BaseAuditable {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "plate", nullable = false)
    private String plate;

    @Column(name = "capacity", nullable = false)
    private Integer capacity;

    @Column(name = "model")
    private String model;

    @Column(name = "is_active", nullable = false)
    private boolean active = true;

    @Enumerated(EnumType.STRING)
    @Column(name = "ownership_type", nullable = false)
    private VehicleOwnershipType ownershipType = VehicleOwnershipType.COMPANY;

    public boolean isRentedWithDriver() {
        return ownershipType == VehicleOwnershipType.RENTED_WITH_DRIVER;
    }

    /**
     * Sabit (varsayılan) şoför — {@code NULL} = atanmamış. Bir şoföre birden çok araç atanabilir.
     * Sefer formunda şoförü önerir; seferdeki gerçek eşleşme {@code trip.driver_id}'dir.
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "assigned_driver_id")
    private Driver assignedDriver;
}
