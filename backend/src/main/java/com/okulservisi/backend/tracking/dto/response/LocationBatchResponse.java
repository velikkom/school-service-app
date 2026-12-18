package com.okulservisi.backend.tracking.dto.response;

/**
 * {@code POST /api/tracking/trips/{tripId}/locations/batch} yanıtı — kaydedilen ({@code accepted}) ve
 * atlanan ({@code skipped}: yinelenen {@code recordedAt} ya da sefer başlangıcından 10 dk'dan eski) nokta
 * sayıları.
 */
public record LocationBatchResponse(int accepted, int skipped) {
}
