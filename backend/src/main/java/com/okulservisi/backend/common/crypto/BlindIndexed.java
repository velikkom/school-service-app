package com.okulservisi.backend.common.crypto;

/** T.C. no kör indeksi taşıyan varlıklar (güvenlik denetimi D-7). */
public interface BlindIndexed {

    String getTcNo();

    void setTcNoHash(String tcNoHash);

    /** {@code true} ise kör indeks boş bırakılır (D-1 çakışma incelemesi). */
    default boolean isTcNoIndexSuppressed() {
        return false;
    }
}
