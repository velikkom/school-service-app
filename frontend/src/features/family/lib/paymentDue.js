import { dayOfMonthText } from "@/lib/formatting/dayOfMonth";
// Veli ödeme ekranı: ekstredeki §32 ek alanları (paymentDueDay, overdueAmount, daysOverdue) için saf yardımcılar.

function toNumber(value) {
  if (value === null || value === undefined || value === "") return null;
  const n = typeof value === "number" ? value : Number(value);
  return Number.isFinite(n) ? n : null;
}


export { dayOfMonthText };

/**
 * Ekstre → ödeme durumu. Alanlar yoksa (eski yanıt) uyarı gösterilmez.
 * @returns {{ dueDay: number|null, overdueAmount: string|null, daysOverdue: number|null, isOverdue: boolean }}
 */
export function paymentDueInfo(statement) {
  const due = toNumber(statement?.paymentDueDay);
  const amount = toNumber(statement?.overdueAmount);
  const days = toNumber(statement?.daysOverdue);
  return {
    dueDay: due && due > 0 ? due : null,
    overdueAmount: amount !== null ? statement.overdueAmount : null,
    daysOverdue: days,
    isOverdue: amount !== null && amount > 0,
  };
}

/** "Son ödeme günü: her ayın 5'i" — ayarsızsa null. */
export function dueDayText(dueDay) {
  const n = toNumber(dueDay);
  return n && n > 0 ? `Son ödeme günü: her ayın ${dayOfMonthText(n)}` : null;
}

/** Gecikme süresi metni ("12 gündür gecikmede"); 0/bilinmiyorsa null. */
export function overdueDaysText(daysOverdue) {
  const n = toNumber(daysOverdue);
  if (n === null || n <= 0) return null;
  return `${n} gündür gecikmede`;
}
