package com.okulservisi.backend.student.dto.request;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * docs/API.md "3. Öğrenci": {@code POST /api/students} (ADMIN) — {@code fullName}, {@code birthDate},
 * {@code tcNo} (opsiyonel), {@code schoolId} (opsiyonel — §20'deki {@code school} listesinden seçilir,
 * {@code StudentService} seçilen okulun adını {@code schoolName}'e senkron yazar), {@code grade}.
 * {@code id}/{@code isActive}/{@code createdAt} gibi sistem alanları istemciden kabul edilmez.
 */
public record StudentCreateRequest(
        @NotBlank(message = "Ad soyad zorunludur.") String fullName,
        @NotNull(message = "Doğum tarihi zorunludur.") LocalDate birthDate,
        @Pattern(regexp = "\\d{11}", message = "T.C. kimlik numarası 11 hane olmalıdır.") String tcNo,
        Long schoolId,
        String grade,
        /* V20: ev adresi = öğrencinin durağı (bkz. HomeStopService). */
        @jakarta.validation.constraints.Size(max = 100, message = "İl en fazla 100 karakter olabilir.") String city,
        @jakarta.validation.constraints.Size(max = 100, message = "İlçe en fazla 100 karakter olabilir.") String district,
        @jakarta.validation.constraints.Size(max = 100, message = "Mahalle en fazla 100 karakter olabilir.") String neighborhood,
        @jakarta.validation.constraints.Size(max = 300, message = "Adres en fazla 300 karakter olabilir.") String addressLine,
        /* V24: evin konumu (ikisi birlikte). */
        @DecimalMin(value = "-90", message = "Enlem -90 ile 90 arasında olmalıdır.")
        @DecimalMax(value = "90", message = "Enlem -90 ile 90 arasında olmalıdır.") BigDecimal latitude,
        @DecimalMin(value = "-180", message = "Boylam -180 ile 180 arasında olmalıdır.")
        @DecimalMax(value = "180", message = "Boylam -180 ile 180 arasında olmalıdır.") BigDecimal longitude) {

    public StudentCreateRequest(String fullName, LocalDate birthDate, String tcNo, Long schoolId, String grade) {
        this(fullName, birthDate, tcNo, schoolId, grade, null, null, null, null);
    }

    /** Konumsuz kurucu (V24 öncesi çağrılarla uyum). */
    public StudentCreateRequest(String fullName, LocalDate birthDate, String tcNo, Long schoolId, String grade,
            String city, String district, String neighborhood, String addressLine) {
        this(fullName, birthDate, tcNo, schoolId, grade, city, district, neighborhood, addressLine, null, null);
    }
}
