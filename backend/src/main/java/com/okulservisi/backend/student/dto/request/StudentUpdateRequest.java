package com.okulservisi.backend.student.dto.request;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Pattern;
import java.math.BigDecimal;
import java.time.LocalDate;

/** Kısmi güncelleme (PATCH, ADMIN). Tüm alanlar opsiyoneldir — {@code null} alan dokunulmadan
 * bırakılır (bu yüzden {@code schoolId} ile mevcut okul ataması bu endpoint'ten TEMİZLENEMEZ,
 * sadece değiştirilebilir; {@code isActive} de buradan değil {@code POST /api/students/{id}/
 * deactivate} üzerinden değiştirilir, bkz. docs/API.md). */
/** Kısmi güncelleme (güvenlik denetimi D-2): null alan değişmez; gönderilen alan boş/aşırı uzun olamaz. */
public record StudentUpdateRequest(
        @jakarta.validation.constraints.Size(max = 150, message = "Ad soyad en fazla 150 karakter olabilir.")
        @Pattern(regexp = "(?s).*\\S.*", message = "Ad soyad boş olamaz.") String fullName,
        LocalDate birthDate,
        @Pattern(regexp = "\\d{11}", message = "T.C. kimlik numarası 11 hane olmalıdır.") String tcNo,
        Long schoolId,
        String grade,
        /* V20: ev adresi = öğrencinin durağı (bkz. HomeStopService). */
        @jakarta.validation.constraints.Size(max = 100, message = "İl en fazla 100 karakter olabilir.") String city,
        @jakarta.validation.constraints.Size(max = 100, message = "İlçe en fazla 100 karakter olabilir.") String district,
        @jakarta.validation.constraints.Size(max = 100, message = "Mahalle en fazla 100 karakter olabilir.") String neighborhood,
        @jakarta.validation.constraints.Size(max = 300, message = "Adres en fazla 300 karakter olabilir.") String addressLine,
        /* V24: evin konumu (ikisi birlikte); clearLocation=true konumu siler (koordinatla birlikte gönderilemez). */
        @DecimalMin(value = "-90", message = "Enlem -90 ile 90 arasında olmalıdır.")
        @DecimalMax(value = "90", message = "Enlem -90 ile 90 arasında olmalıdır.") BigDecimal latitude,
        @DecimalMin(value = "-180", message = "Boylam -180 ile 180 arasında olmalıdır.")
        @DecimalMax(value = "180", message = "Boylam -180 ile 180 arasında olmalıdır.") BigDecimal longitude,
        Boolean clearLocation) {

    public StudentUpdateRequest(String fullName, LocalDate birthDate, String tcNo, Long schoolId, String grade) {
        this(fullName, birthDate, tcNo, schoolId, grade, null, null, null, null);
    }

    /** Konum alanları olmadan kurucu (V24 öncesi çağrılarla uyum). */
    public StudentUpdateRequest(String fullName, LocalDate birthDate, String tcNo, Long schoolId, String grade,
            String city, String district, String neighborhood, String addressLine) {
        this(fullName, birthDate, tcNo, schoolId, grade, city, district, neighborhood, addressLine, null, null, null);
    }
}
