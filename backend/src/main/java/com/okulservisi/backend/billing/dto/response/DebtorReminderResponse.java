package com.okulservisi.backend.billing.dto.response;

import java.util.List;

/**
 * docs/API.md §32 {@code POST /api/billing/debtors/reminders} → {@code { sent, skipped: [{ studentId, reason }],
 * recipientCount }}. {@code reason} ∈ {@code NO_DEBT}, {@code NO_PARENT}, {@code ALREADY_SENT_TODAY},
 * {@code NOT_FOUND}; {@code recipientCount} yeni bildirim alan benzersiz veli hesabı sayısıdır.
 */
public record DebtorReminderResponse(List<Long> sent, List<Skipped> skipped, int recipientCount) {

    public record Skipped(Long studentId, String reason) {
    }
}
