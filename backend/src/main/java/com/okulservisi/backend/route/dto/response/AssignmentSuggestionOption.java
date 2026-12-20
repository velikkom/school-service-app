package com.okulservisi.backend.route.dto.response;

/**
 * V24 (2026-12-20, docs/API.md §8 "Otomatik atama önerisi"): önerilen bir güzergâh. {@code basis} =
 * {@code "DISTANCE"} (öğrencinin konumuna en yakın durak: {@code distanceMeters}, {@code nearestStopName}) ya da
 * {@code "NEIGHBORHOOD"} (güzergâhta aynı il/ilçe/mahalleden aktif atanmış öğrenci: {@code sameNeighborhoodCount}).
 * {@code load} = güzergâhın o yön+tarihteki aktif atama sayısı; {@code capacity} = en son seferin aracının
 * kapasitesi (sefer yoksa {@code null}).
 */
public record AssignmentSuggestionOption(
        Long routeId,
        String routeName,
        String basis,
        Integer distanceMeters,
        Integer sameNeighborhoodCount,
        String nearestStopName,
        int load,
        Integer capacity) {
}
