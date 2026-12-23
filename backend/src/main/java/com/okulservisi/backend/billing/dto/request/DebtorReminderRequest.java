package com.okulservisi.backend.billing.dto.request;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

/** docs/API.md §32 {@code POST /api/billing/debtors/reminders} {@code { studentIds: [..] }} — 1–200 öğrenci. */
public record DebtorReminderRequest(
        @NotEmpty(message = "studentIds en az bir öğrenci içermelidir.")
        @Size(max = 200, message = "studentIds en fazla 200 öğrenci içerebilir.")
        List<@NotNull(message = "studentIds boş değer içeremez.") Long> studentIds) {
}
