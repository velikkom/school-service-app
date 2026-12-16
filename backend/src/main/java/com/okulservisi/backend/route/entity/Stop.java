package com.okulservisi.backend.route.entity;

import com.okulservisi.backend.common.entity.BaseAuditable;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.LocalTime;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** {@code stop} tablosu — bir route içindeki durak, {@code sequenceNo} route içinde benzersizdir. */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "stop")
public class Stop extends BaseAuditable {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "route_id", nullable = false)
    private Route route;

    @Column(name = "name", nullable = false)
    private String name;

    @Column(name = "sequence_no", nullable = false)
    private Integer sequenceNo;

    @Column(name = "planned_time", nullable = false)
    private LocalTime plannedTime;

    /** V20: ev durağı mı (öğrenci adresinden otomatik) yoksa elle açılmış ortak durak mı. */
    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false)
    private StopKind kind = StopKind.MANUAL;

    /** V20: HOME durakta normalize adresin SHA-256 özeti; aynı güzergâhta aynı adres tek durak olur. */
    @Column(name = "address_key")
    private String addressKey;

    /** V20: HOME durakta adresin okunur kopyası (şoför/hostes yolcu listesi için). */
    @Column(name = "address_text")
    private String addressText;

    /** V22: haritadaki iğne (ikisi birlikte dolu ya da boş). */
    @Column(name = "latitude", precision = 9, scale = 6)
    private java.math.BigDecimal latitude;

    @Column(name = "longitude", precision = 9, scale = 6)
    private java.math.BigDecimal longitude;

    /** V22: şoföre/hostese tarif notu, örn. "Çıtır Ekmek Fırını yanı". */
    @Column(name = "note")
    private String note;
}
