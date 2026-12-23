package com.okulservisi.backend.serviceplan.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * docs/API.md §33 — her gün 01:00 (Europe/Istanbul) plan ufkunu doldurur. "Nasıl" {@link ServicePlanGenerator}
 * içindedir; testler {@link ServicePlanGenerator#run(java.time.LocalDate)} metodunu doğrudan çağırır. Cron tetiklemesi
 * {@code app.service-plan.scheduler.enabled=false} ile kapatılır; bu ayar verilmezse §28 zamanlayıcılarının
 * {@code app.notifications.scheduler.enabled} değeri kullanılır (testlerde kapalı).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ServicePlanScheduler {

    private final ServicePlanGenerator generator;

    @Value("${app.service-plan.scheduler.enabled:${app.notifications.scheduler.enabled:true}}")
    private boolean cronEnabled = true;

    @Scheduled(cron = "0 0 1 * * *", zone = "Europe/Istanbul")
    public void runDaily() {
        if (!cronEnabled) {
            return;
        }
        ServicePlanGenerator.Result result = generator.run(generator.today());
        log.info("Servis planı üretimi: {} sefer oluşturuldu, {} gün atlandı.", result.created(), result.skipped().size());
    }
}
