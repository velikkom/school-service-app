package com.okulservisi.backend.settings.dto.request;

import com.okulservisi.backend.common.validation.ValidTrPhone;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

/**
 * docs/API.md "17. Kurum ayarları" — {@code PATCH /api/settings} {@code {name?, address?, phone?,
 * reportHeaderNote?, defaultMonthlyFee?}}. PATCH yarı-kısmi güncelleme semantiğindedir: {@code null}
 * bırakılan alan DEĞİŞTİRİLMEZ (mevcut değer korunur); bir alanı BOŞALTMAK isteniyorsa boş string
 * ({@code ""}) gönderilir (NULL ile "belirtilmedi" arasındaki fark budur) — {@code defaultMonthlyFee}
 * sayısal bir alan olduğu için bu "boşaltma" mekanizmasına sahip değildir (docs/API.md'de de ayrıca
 * tanımlanmamıştır), sadece {@code null}=değişmez semantiği geçerlidir.
 *
 * <p>§32 (V28): {@code paymentDueDay} 0–28 ({@code 0} → ayar kapatılır, {@code null} saklanır);
 * {@code reminderDaysBefore} 0–10. Aralık dışı → 400. Gönderilmeyen ({@code null}) alan değişmez.
 */
public record InstitutionSettingsUpdateRequest(
        @Size(min = 1, max = 200, message = "name 1-200 karakter olmalıdır.") String name,
        @Size(max = 255, message = "address en fazla 255 karakter olmalıdır.") String address,
        @ValidTrPhone String phone,
        @Size(max = 255, message = "reportHeaderNote en fazla 255 karakter olmalıdır.") String reportHeaderNote,
        @Positive(message = "defaultMonthlyFee pozitif olmalıdır.") BigDecimal defaultMonthlyFee,
        @Min(value = 0, message = "paymentDueDay 1-28 arasında olmalıdır (kapatmak için 0).")
        @Max(value = 28, message = "paymentDueDay 1-28 arasında olmalıdır (kapatmak için 0).") Integer paymentDueDay,
        @Min(value = 0, message = "reminderDaysBefore 0-10 arasında olmalıdır.")
        @Max(value = 10, message = "reminderDaysBefore 0-10 arasında olmalıdır.") Integer reminderDaysBefore) {
}
