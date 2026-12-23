package com.okulservisi.backend.payment.dto.response;

import java.math.BigDecimal;
import java.util.List;

/**
 * docs/API.md §13 {@code GET /api/students/{id}/statement}. §32 ek alanları (yalnız ekleme): {@code paymentDueDay}
 * (kurumun son ödeme günü, {@code null} olabilir), {@code overdueAmount} (gecikmiş dönemlerin kalan toplamı) ve
 * {@code daysOverdue} (en eski gecikmiş dönemden bu yana gün; gecikme yoksa veya son ödeme günü ayarlı değilse 0).
 */
public record StudentStatementResponse(
        Long studentId,
        List<StatementEntryResponse> entries,
        BigDecimal currentBalance,
        Integer paymentDueDay,
        BigDecimal overdueAmount,
        int daysOverdue) {
}
