package com.okulservisi.backend.student.entity;

import com.okulservisi.backend.common.crypto.BlindIndexListener;
import com.okulservisi.backend.common.crypto.BlindIndexed;
import com.okulservisi.backend.common.crypto.EncryptedStringConverter;
import com.okulservisi.backend.common.entity.BaseAuditable;
import com.okulservisi.backend.school.entity.School;
import com.okulservisi.backend.user.entity.User;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import java.time.LocalDate;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** {@code student} tablosu. {@code user} alanı, öğrencinin kendi hesabıyla (STUDENT rolü) girişi varsa bağlanır. */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "student")
@EntityListeners(BlindIndexListener.class)
public class Student extends BaseAuditable implements BlindIndexed {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id")
    private User user;

    @Column(name = "full_name", nullable = false)
    private String fullName;

    @Column(name = "birth_date", nullable = false)
    private LocalDate birthDate;

    /** Güvenlik denetimi D-7: veritabanında AES-GCM ile şifreli tutulur ({@link EncryptedStringConverter}). */
    @Convert(converter = EncryptedStringConverter.class)
    @Column(name = "tc_no")
    private String tcNo;

    /** D-7: T.C. no kör indeksi (HMAC-SHA256); tekillik/arama bunun üzerinden. {@link BlindIndexListener} doldurur. */
    @Column(name = "tc_no_hash")
    private String tcNoHash;

    /** D-1: veli öz-kaydında T.C. no başka bir öğrencide kayıtlıydı; ADMIN incelemesine kadar kör indeks boş kalır. */
    @Column(name = "tc_conflict", nullable = false)
    private boolean tcConflict;

    @Column(name = "school_name")
    private String schoolName;

    /** 2026-10-25, veli öz-kayıt sihirbazı (bkz. docs/API.md §19/§20) — nullable, ADMIN'in doğrudan
     * oluşturduğu öğrencilerde {@code null} kalabilir (mevcut {@code schoolName} serbest metin alanı
     * geriye dönük uyum için DOKUNULMADAN kalır, ikisi birlikte var olur). */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "school_id")
    private School school;

    @Column(name = "grade")
    private String grade;

    @Column(name = "is_active", nullable = false)
    private boolean active = true;

    /** 2026-10-25, veli öz-kayıt sihirbazı (bkz. docs/API.md §19) — nullable, ADMIN'in doğrudan
     * oluşturduğu öğrencilerde boş bırakılabilir. */
    @Enumerated(EnumType.STRING)
    @Column(name = "gender")
    private Gender gender;

    @Convert(converter = EncryptedStringConverter.class)
    @Column(name = "health_note")
    private String healthNote;

    @Column(name = "city")
    private String city;

    @Column(name = "district")
    private String district;

    @Column(name = "neighborhood")
    private String neighborhood;

    @Column(name = "address_line")
    private String addressLine;

    /** V24: evin haritadaki yeri (ikisi birlikte ya da ikisi de {@code null}; DB CHECK'li). */
    @Column(name = "latitude", precision = 9, scale = 6)
    private java.math.BigDecimal latitude;

    @Column(name = "longitude", precision = 9, scale = 6)
    private java.math.BigDecimal longitude;

    /** V24: konum girilmiş mi. */
    public boolean hasLocation() {
        return latitude != null && longitude != null;
    }

    @Override
    public boolean isTcNoIndexSuppressed() {
        return tcConflict;
    }
}
