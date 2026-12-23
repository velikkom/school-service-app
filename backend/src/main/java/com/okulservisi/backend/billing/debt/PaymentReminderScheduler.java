package com.okulservisi.backend.billing.debt;

import java.time.Clock;
import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * docs/API.md §32 "Otomatik hatırlatmalar" — her gün 10:00 (Europe/Istanbul). "Nasıl" {@link PaymentReminderService}
 * içindedir; bu sınıf yalnız "ne zaman"ı belirler. Saat enjekte edilen {@link Clock}'tan okunur; testler
 * {@link #run(LocalDate)} metodunu doğrudan çağırır (sonucu döndüren odur; {@code @Scheduled} {@link #runDaily()}
 * {@code void}'dir — Sprint 13 B6). Cron tetiklemesi §28 zamanlayıcılarıyla aynı
 * {@code app.notifications.scheduler.enabled=false} ayarıyla kapatılır (testlerde kapalı). Olay anahtarları
 * deterministik olduğundan metot istenildiği kadar yeniden çalıştırılabilir; sunucu birkaç gün kapalı kalsa da
 * "yaklaşan" penceresi içinde yetişir.
 */
@Component
@RequiredArgsConstructor
public class PaymentReminderScheduler {

    private final PaymentReminderService paymentReminderService;
    private final Clock clock;

    @Value("${app.notifications.scheduler.enabled:true}")
    private boolean cronEnabled = true;

    @Scheduled(cron = "0 0 10 * * *", zone = "Europe/Istanbul")
    public void runDaily() {
        if (!cronEnabled) {
            return;
        }
        run(LocalDate.now(clock.withZone(StudentDebtService.ZONE)));
    }

    /** @param today Europe/Istanbul günü. */
    public PaymentReminderService.AutoRunResult run(LocalDate today) {
        return paymentReminderService.runAutomatic(today);
    }
}
