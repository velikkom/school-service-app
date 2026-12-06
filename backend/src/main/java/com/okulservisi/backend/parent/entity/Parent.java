package com.okulservisi.backend.parent.entity;

import com.okulservisi.backend.common.crypto.BlindIndexListener;
import com.okulservisi.backend.common.crypto.BlindIndexed;
import com.okulservisi.backend.common.crypto.EncryptedStringConverter;
import com.okulservisi.backend.common.entity.BaseAuditable;
import com.okulservisi.backend.user.entity.User;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** {@code parent} tablosu — her veli bir {@code User} (role=PARENT) ile 1-1 ilişkilidir. */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "parent")
@EntityListeners(BlindIndexListener.class)
public class Parent extends BaseAuditable implements BlindIndexed {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(name = "full_name", nullable = false)
    private String fullName;

    @Column(name = "phone")
    private String phone;

    /** Güvenlik denetimi D-7: AES-GCM ile şifreli saklanır. */
    @Convert(converter = EncryptedStringConverter.class)
    @Column(name = "tc_no")
    private String tcNo;

    /** D-7: kör indeks; {@link BlindIndexListener} her yazmada yeniden hesaplar. */
    @Column(name = "tc_no_hash")
    private String tcNoHash;
}
