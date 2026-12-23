package com.okulservisi.backend.billing.debt;

import com.okulservisi.backend.billing.debt.DebtQueryRepository.ParentLink;
import com.okulservisi.backend.billing.debt.DebtQueryRepository.StudentInfo;
import com.okulservisi.backend.billing.debt.StudentDebtCalculator.StudentDebt;
import com.okulservisi.backend.billing.debt.StudentDebtCalculator.UnpaidPeriod;
import com.okulservisi.backend.billing.dto.response.DebtorListResponse;
import com.okulservisi.backend.common.exception.BadRequestException;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * docs/API.md §32 {@code GET /api/billing/debtors} — bakiyesi &gt; 0 olan öğrenciler. Sabit sayıda küme tabanlı
 * sorgu (tahakkuk, ödeme, öğrenci, veli bağı, son hatırlatma); öğrenci başına sorgu yok.
 *
 * <ul>
 *   <li>Sıra: {@code daysOverdue} azalan ({@code null} en sonda), {@code overdueAmount} azalan, ad (Türkçe), id.
 *       Her satırdaki {@code parents} Türkçe ada göre (eşitlikte veli id). Sıralama Java'da {@link java.text.Collator}
 *       ile yapılır; DB collation'ına bağlı değildir (CSV de aynı satırları kullanır).</li>
 *   <li>{@code minDaysOverdue}: {@code daysOverdue ≥ min}; son ödeme günü ayarlı değilken {@code daysOverdue}
 *       {@code null}'dur ve 0 sayılır.</li>
 *   <li>{@code q}: öğrenci veya (aktif bağlı) veli adında, Türkçe büyük/küçük harf duyarsız (ayrıca ı/i farkı
 *       gözetilmez).</li>
 *   <li>{@code schoolId}: öğrencinin okul kaydı.</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
public class DebtorService {

    private static final Locale TR = Locale.forLanguageTag("tr-TR");

    private final StudentDebtService studentDebtService;
    private final DebtQueryRepository debtQueryRepository;

    @Transactional(readOnly = true)
    public DebtorListResponse list(Integer minDaysOverdue, Long schoolId, String q) {
        if (minDaysOverdue != null && minDaysOverdue < 0) {
            throw new BadRequestException("minDaysOverdue 0 veya daha büyük olmalıdır.");
        }
        LocalDate today = studentDebtService.today();
        Integer dueDay = studentDebtService.paymentSettings().dueDay();
        Map<Long, StudentDebt> debts = studentDebtService.compute(null, dueDay, today);
        debts.values().removeIf(debt -> !debt.hasDebt());

        Map<Long, StudentInfo> students = debtQueryRepository.studentInfo(null);
        Map<Long, List<ParentLink>> parents = debtQueryRepository.activeParentLinks(null);
        Map<Long, Instant> lastReminders = debtQueryRepository.lastReminderAt(null);
        String needle = q == null || q.isBlank() ? null : fold(q.trim());
        // Sprint 13 B7: veli ve öğrenci sırası DB collation'ından bağımsız, Java'da Türkçe alfabeyle (eşitlikte id).
        java.text.Collator collator = java.text.Collator.getInstance(TR);
        Comparator<String> trName = Comparator.nullsLast(collator::compare);
        Comparator<DebtorListResponse.ParentContact> parentOrder = Comparator
                .comparing(DebtorListResponse.ParentContact::fullName, trName)
                .thenComparing(DebtorListResponse.ParentContact::parentId,
                        Comparator.nullsLast(Comparator.naturalOrder()));

        List<DebtorListResponse.Row> rows = new ArrayList<>();
        for (StudentDebt debt : debts.values()) {
            StudentInfo info = students.get(debt.studentId());
            if (info == null) {
                continue;
            }
            if (schoolId != null && !schoolId.equals(info.schoolId())) {
                continue;
            }
            int days = debt.daysOverdue() == null ? 0 : debt.daysOverdue();
            if (minDaysOverdue != null && days < minDaysOverdue) {
                continue;
            }
            List<ParentLink> links = parents.getOrDefault(debt.studentId(), List.of());
            if (needle != null && !matches(needle, info, links)) {
                continue;
            }
            rows.add(new DebtorListResponse.Row(debt.studentId(), info.fullName(), info.schoolName(),
                    links.stream().map(l -> new DebtorListResponse.ParentContact(l.parentId(), l.fullName(), l.phone()))
                            .sorted(parentOrder)
                            .toList(),
                    debt.balance(), debt.overdueAmount(),
                    debt.unpaidPeriods().stream().map(UnpaidPeriod::period).toList(), debt.oldestUnpaidPeriod(),
                    debt.oldestUnpaidDueDate(), debt.daysOverdue(), lastReminders.get(debt.studentId())));
        }
        rows.sort(Comparator
                .comparing(DebtorListResponse.Row::daysOverdue, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(DebtorListResponse.Row::overdueAmount, Comparator.reverseOrder())
                .thenComparing(DebtorListResponse.Row::fullName, trName)
                .thenComparing(DebtorListResponse.Row::studentId));

        BigDecimal balance = BigDecimal.ZERO;
        BigDecimal overdue = BigDecimal.ZERO;
        for (DebtorListResponse.Row row : rows) {
            balance = balance.add(row.balance());
            overdue = overdue.add(row.overdueAmount());
        }
        return new DebtorListResponse(today, dueDay, new DebtorListResponse.Totals(rows.size(), balance, overdue), rows);
    }

    private static boolean matches(String needle, StudentInfo info, List<ParentLink> links) {
        if (info.fullName() != null && fold(info.fullName()).contains(needle)) {
            return true;
        }
        for (ParentLink link : links) {
            if (link.fullName() != null && fold(link.fullName()).contains(needle)) {
                return true;
            }
        }
        return false;
    }

    /** Türkçe küçük harf + ı→i (ör. "IŞIK", "Işık", "isik" aynı aranır). */
    static String fold(String value) {
        return value.toLowerCase(TR).replace('ı', 'i');
    }
}
