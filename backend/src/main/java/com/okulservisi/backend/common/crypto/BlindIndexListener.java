package com.okulservisi.backend.common.crypto;

import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import org.springframework.stereotype.Component;

/**
 * Her yazmadan önce {@code tc_no_hash} kör indeksini düz T.C. no'dan yeniden hesaplar (D-7). Böylece
 * MapStruct kısmi güncellemeleri dahil hiçbir yazma yolu indeksi eski bırakamaz. Spring Boot'un Hibernate
 * bean container'ı bu dinleyiciye {@link SensitiveDataCipher} enjekte eder.
 */
@Component
public class BlindIndexListener {

    private final SensitiveDataCipher cipher;

    public BlindIndexListener(SensitiveDataCipher cipher) {
        this.cipher = cipher;
    }

    @PrePersist
    @PreUpdate
    public void refresh(Object entity) {
        if (entity instanceof BlindIndexed indexed) {
            indexed.setTcNoHash(indexed.isTcNoIndexSuppressed() ? null : cipher.blindIndex(indexed.getTcNo()));
        }
    }
}
