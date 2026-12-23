package com.okulservisi.backend.billing.debt;

import com.okulservisi.backend.billing.debt.DebtQueryRepository.ParentLink;
import com.okulservisi.backend.billing.debt.DebtQueryRepository.StudentInfo;
import com.okulservisi.backend.billing.debt.StudentDebtCalculator.StudentDebt;
import com.okulservisi.backend.billing.debt.StudentDebtCalculator.UnpaidPeriod;
import com.okulservisi.backend.billing.dto.response.DebtorReminderResponse;
import com.okulservisi.backend.notification.entity.NotificationCategory;
import com.okulservisi.backend.notification.repository.NotificationRepository;
import com.okulservisi.backend.notification.service.NotificationLinks;
import com.okulservisi.backend.notification.service.OperationalNotificationService;
import com.okulservisi.backend.user.entity.User;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * docs/API.md §32 — ödeme hatırlatmaları. Bildirimler {@link OperationalNotificationService} ile yazılır: kategori
 * {@code REMINDER}, link {@code /odemeler}; {@code event_key} ile alıcı başına tekrar etmez ve Web Push (§29) tercih
 * kuralları geçerlidir. Alıcılar: öğrencinin aktif veli bağı olan ve hesabı aktif velileri.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentReminderService {

    /** Gecikti bildirimi yalnız son ödeme tarihi son bu kadar gün içinde olan dönemler için gider. */
    public static final int LATE_NOTICE_WINDOW_DAYS = 45;

    /** Elle hatırlatmada atlanma nedenleri (§32). */
    public enum SkipReason { NO_DEBT, NO_PARENT, ALREADY_SENT_TODAY, NOT_FOUND }

    private final StudentDebtService studentDebtService;
    private final DebtQueryRepository debtQueryRepository;
    private final OperationalNotificationService notificationService;
    private final NotificationRepository notificationRepository;

    /** Otomatik çalıştırma sonucu (yeni yazılan bildirim sayıları). */
    public record AutoRunResult(int dueNotifications, int lateNotifications) {
    }

    /**
     * Otomatik hatırlatmalar ({@code today} = Europe/Istanbul günü). {@code paymentDueDay} {@code null} ise hiçbir şey
     * yapmaz. Her ödenmemiş dönem için:
     * <ul>
     *   <li>Yaklaşan: {@code dueDate − reminderDaysBefore ≤ today ≤ dueDate} → {@code pay-due:<studentId>:<period>}</li>
     *   <li>Gecikti: {@code dueDate < today} ve {@code dueDate ≥ today − 45} → {@code pay-late:<studentId>:<period>}</li>
     * </ul>
     * Sözleşmesi bitmiş/pasif öğrenci de dahildir (borç sürer); velisi olmayan öğrenci atlanır.
     */
    @Transactional
    public AutoRunResult runAutomatic(LocalDate today) {
        StudentDebtService.PaymentSettings settings = studentDebtService.paymentSettings();
        if (settings.dueDay() == null) {
            return new AutoRunResult(0, 0);
        }
        Map<Long, StudentDebt> debts = studentDebtService.compute(null, settings.dueDay(), today);
        debts.values().removeIf(debt -> !debt.hasDebt() || debt.unpaidPeriods().isEmpty());
        if (debts.isEmpty()) {
            return new AutoRunResult(0, 0);
        }
        Collection<Long> ids = debts.keySet();
        Map<Long, List<ParentLink>> parents = debtQueryRepository.activeParentLinks(ids);
        Map<Long, StudentInfo> students = debtQueryRepository.studentInfo(ids);
        LocalDate lateWindowStart = today.minusDays(LATE_NOTICE_WINDOW_DAYS);
        int due = 0;
        int late = 0;
        for (StudentDebt debt : debts.values()) {
            List<User> recipients = recipients(parents.get(debt.studentId()));
            StudentInfo info = students.get(debt.studentId());
            if (recipients.isEmpty() || info == null) {
                continue;
            }
            for (UnpaidPeriod period : debt.unpaidPeriods()) {
                LocalDate dueDate = period.dueDate();
                if (dueDate == null) {
                    continue;
                }
                if (!today.isAfter(dueDate) && !today.isBefore(dueDate.minusDays(settings.reminderDaysBefore()))) {
                    due += notificationService.notify(recipients, NotificationCategory.REMINDER,
                            PaymentReminderLabels.DUE_TITLE,
                            PaymentReminderLabels.dueBody(info.fullName(), period.period(), dueDate),
                            PaymentReminderLabels.dueKey(debt.studentId(), period.period()), NotificationLinks.PAYMENTS);
                } else if (today.isAfter(dueDate) && !dueDate.isBefore(lateWindowStart)) {
                    late += notificationService.notify(recipients, NotificationCategory.REMINDER,
                            PaymentReminderLabels.LATE_TITLE,
                            PaymentReminderLabels.lateBody(info.fullName(), period.period()),
                            PaymentReminderLabels.lateKey(debt.studentId(), period.period()), NotificationLinks.PAYMENTS);
                }
            }
        }
        log.info("Ödeme hatırlatmaları: tarih={} borçlu={} yaklaşan={} gecikti={}", today, debts.size(), due, late);
        return new AutoRunResult(due, late);
    }

    /**
     * {@code POST /api/billing/debtors/reminders} — "tek tıkla hatırlat". Yinelenen kimlikler bir kez işlenir (ilk
     * sırası korunur). Kontrol sırası: {@code NOT_FOUND} → {@code NO_DEBT} → {@code NO_PARENT} →
     * {@code ALREADY_SENT_TODAY} (hiçbir veliye yeni bildirim yazılmadıysa: bugün zaten gönderilmiş).
     */
    @Transactional
    public DebtorReminderResponse sendManual(List<Long> studentIds) {
        LocalDate today = studentDebtService.today();
        List<Long> ids = new ArrayList<>(new LinkedHashSet<>(studentIds));
        Map<Long, StudentInfo> students = debtQueryRepository.studentInfo(ids);
        Integer dueDay = studentDebtService.paymentSettings().dueDay();
        Map<Long, StudentDebt> debts = studentDebtService.compute(ids, dueDay, today);
        Map<Long, List<ParentLink>> parents = debtQueryRepository.activeParentLinks(ids);

        // Sprint 13 B4: "bugün gönderildi mi" kontrolü öğrenci/veli başına ayrı sorgu yerine tek toplu sorguyla.
        Set<String> alreadySent = alreadySentToday(ids, today);

        List<Long> sent = new ArrayList<>();
        List<DebtorReminderResponse.Skipped> skipped = new ArrayList<>();
        Set<Long> reachedUsers = new HashSet<>();
        for (Long id : ids) {
            StudentInfo info = students.get(id);
            if (info == null) {
                skipped.add(new DebtorReminderResponse.Skipped(id, SkipReason.NOT_FOUND.name()));
                continue;
            }
            StudentDebt debt = debts.get(id);
            if (debt == null || !debt.hasDebt()) {
                skipped.add(new DebtorReminderResponse.Skipped(id, SkipReason.NO_DEBT.name()));
                continue;
            }
            List<User> recipients = recipients(parents.get(id));
            if (recipients.isEmpty()) {
                skipped.add(new DebtorReminderResponse.Skipped(id, SkipReason.NO_PARENT.name()));
                continue;
            }
            String eventKey = PaymentReminderLabels.manualKey(id, today);
            // Bugün bu öğrenci için henüz hatırlatma almamış veliler (recipientCount benzersiz alıcı sayar).
            List<User> fresh = recipients.stream()
                    .filter(user -> !alreadySent.contains(sentKey(user.getId(), eventKey)))
                    .toList();
            int inserted = fresh.isEmpty() ? 0 : notificationService.notify(fresh, NotificationCategory.REMINDER,
                    PaymentReminderLabels.MANUAL_TITLE, PaymentReminderLabels.manualBody(info.fullName()),
                    eventKey, NotificationLinks.PAYMENTS);
            if (inserted == 0) {
                skipped.add(new DebtorReminderResponse.Skipped(id, SkipReason.ALREADY_SENT_TODAY.name()));
            } else {
                sent.add(id);
                fresh.forEach(user -> reachedUsers.add(user.getId()));
            }
        }
        return new DebtorReminderResponse(sent, skipped, reachedUsers.size());
    }

    /** Bugünkü elle hatırlatma anahtarlarına sahip mevcut bildirimlerin {@link #sentKey} kümesi (tek sorgu). */
    private Set<String> alreadySentToday(List<Long> studentIds, LocalDate today) {
        if (studentIds.isEmpty()) {
            return Set.of();
        }
        List<String> keys = studentIds.stream().map(id -> PaymentReminderLabels.manualKey(id, today)).toList();
        Set<String> result = new HashSet<>();
        for (NotificationRepository.RecipientEventKey row : notificationRepository.findRecipientEventKeys(keys)) {
            result.add(sentKey(row.getRecipientId(), row.getEventKey()));
        }
        return result;
    }

    private static String sentKey(Long recipientId, String eventKey) {
        return recipientId + "|" + eventKey;
    }

    /** Aktif bağı olan ve hesabı aktif veliler (tekilleştirme {@link OperationalNotificationService}'te de yapılır). */
    private static List<User> recipients(List<ParentLink> links) {
        if (links == null) {
            return List.of();
        }
        List<User> users = new ArrayList<>(links.size());
        for (ParentLink link : links) {
            if (link.user() != null && link.user().isActive()) {
                users.add(link.user());
            }
        }
        return users;
    }
}
