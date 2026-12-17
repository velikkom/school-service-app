package com.okulservisi.backend.route.entity;

import com.okulservisi.backend.common.entity.BaseAuditable;
import com.okulservisi.backend.school.entity.School;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** {@code route} tablosu. */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "route")
public class Route extends BaseAuditable {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "name", nullable = false)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "direction", nullable = false)
    private RouteDirection direction;

    /**
     * V22: hedef saat. MORNING (Toplama, ev → okul) için okula varış, AFTERNOON (Dağıtım, okul → ev) için okuldan
     * çıkış saati. Eski kayıtlarda {@code null} olabilir. Sefer çakışma aralığına katılır.
     */
    @Column(name = "target_time")
    private java.time.LocalTime targetTime;

    /**
     * V23: güzergâhın okulu (isteğe bağlı). Toplamada güzergâh bu okulda biter, Dağıtımda bu okuldan başlar.
     * Pasif okul da bağlı kalabilir.
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "school_id")
    private School school;

    @Column(name = "is_active", nullable = false)
    private boolean active = true;
}
