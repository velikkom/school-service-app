package com.okulservisi.backend.serviceplan.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** {@code service_holiday} (V29, §33): bu günlerde plandan sefer üretilmez. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "service_holiday")
public class ServiceHoliday {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "holiday_date", nullable = false, unique = true)
    private LocalDate date;

    @Column(name = "name", nullable = false, length = 100)
    private String name;

    @Column(name = "created_at", nullable = false, insertable = false, updatable = false)
    private Instant createdAt;

    public ServiceHoliday(LocalDate date, String name) {
        this.date = date;
        this.name = name;
    }
}
