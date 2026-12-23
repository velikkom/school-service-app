package com.okulservisi.backend.billing.dto.response;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * docs/API.md §32 {@code GET /api/billing/debtors}. Tutarlar (BigDecimal) global Jackson ayarıyla 2 ondalıklı metin.
 * {@code dueDay} {@code null} iken {@code dueDate}/{@code daysOverdue} {@code null}, {@code overdueAmount} "0.00".
 * {@code totals} süzgeçlerden sonra listelenen satırlar üzerinden hesaplanır.
 */
public record DebtorListResponse(LocalDate asOf, Integer dueDay, Totals totals, List<Row> rows) {

    public record Totals(long students, BigDecimal balance, BigDecimal overdueAmount) {
    }

    public record Row(Long studentId, String fullName, String schoolName, List<ParentContact> parents,
            BigDecimal balance, BigDecimal overdueAmount, List<String> unpaidPeriods, String oldestUnpaidPeriod,
            LocalDate dueDate, Integer daysOverdue, Instant lastReminderAt) {
    }

    public record ParentContact(Long parentId, String fullName, String phone) {
    }
}
