package com.okulservisi.backend.route.service;

import com.okulservisi.backend.route.entity.Stop;
import com.okulservisi.backend.route.repository.StopRepository;
import java.time.LocalTime;
import java.util.List;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Güzergâh duraklarının sıra numaralarını 1..n yazar. Durak silinince/birleştirilince numaralar
 * atlamasın (ör. 1, 2, 3, 7) diye kullanılır. UNIQUE(route_id, sequence_no) ertelenebilir olmadığından
 * önce geçici negatif numaralar, sonra 1..n yazılır.
 */
@Component
@RequiredArgsConstructor
public class StopSequencer {

    private final StopRepository stopRepository;

    /** Mevcut sırayı koruyarak boşlukları kapatır. */
    @Transactional
    public void compact(Long routeId) {
        List<Stop> stops = stopRepository.findByRouteIdOrderBySequenceNoAsc(routeId);
        boolean contiguous = true;
        for (int i = 0; i < stops.size(); i++) {
            if (stops.get(i).getSequenceNo() != i + 1) {
                contiguous = false;
                break;
            }
        }
        if (!contiguous) {
            apply(stops, false);
        }
    }

    /**
     * Durakları verilen sırayla 1..n numaralar. {@code keepTimeSlots}: bütün durakların saati varsa saatler
     * sıralanıp yeni sıraya pozisyon pozisyon dağıtılır (ilk durak en erken saati alır); böylece sıra değişince
     * saatler geriye gitmez.
     */
    @Transactional
    public void apply(List<Stop> ordered, boolean keepTimeSlots) {
        List<LocalTime> slots = null;
        if (keepTimeSlots && ordered.stream().map(Stop::getPlannedTime).allMatch(Objects::nonNull)) {
            slots = ordered.stream().map(Stop::getPlannedTime).sorted().toList();
        }
        for (int i = 0; i < ordered.size(); i++) {
            ordered.get(i).setSequenceNo(-(i + 1));
        }
        stopRepository.saveAllAndFlush(ordered);
        for (int i = 0; i < ordered.size(); i++) {
            Stop stop = ordered.get(i);
            stop.setSequenceNo(i + 1);
            if (slots != null) {
                stop.setPlannedTime(slots.get(i));
            }
        }
        stopRepository.saveAllAndFlush(ordered);
    }
}
