package com.okulservisi.backend.attendance.dto.request;

import com.okulservisi.backend.common.exception.BadRequestException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * docs/API.md §30 (Sprint 10): yoklama gönderiminin opsiyonel bağlantısız alanları. İkisi de {@code null} ise
 * davranış §10'daki ile birebir aynıdır.
 *
 * @param clientEventId istemcinin kayda verdiği kimlik (idempotency anahtarı)
 * @param recordedAt    kaydın telefonda alındığı an (mikro saniyeye kesilmiş; PostgreSQL hassasiyeti)
 */
public record AttendanceSubmission(UUID clientEventId, Instant recordedAt) {

    /** Kanonik 8-4-4-4-12 onaltılık biçim ({@link UUID#fromString} kısa biçimleri de kabul ettiği için). */
    private static final Pattern UUID_PATTERN =
            Pattern.compile("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");

    public static final AttendanceSubmission NONE = new AttendanceSubmission(null, null);

    /** Biçim bozuk {@code clientEventId} → {@code 400}. */
    public static AttendanceSubmission of(String clientEventId, Instant recordedAt) {
        UUID id = null;
        if (clientEventId != null) {
            String value = clientEventId.trim();
            if (!UUID_PATTERN.matcher(value).matches()) {
                throw new BadRequestException("clientEventId geçerli bir UUID olmalıdır.");
            }
            id = UUID.fromString(value);
        }
        return new AttendanceSubmission(id, recordedAt == null ? null : recordedAt.truncatedTo(ChronoUnit.MICROS));
    }

    /** Geç gönderim (tamamlanmış sefer) yalnız iki alan birlikte verildiğinde mümkündür. */
    public boolean offline() {
        return clientEventId != null && recordedAt != null;
    }
}
