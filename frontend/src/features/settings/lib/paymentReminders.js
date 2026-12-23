// Ödeme hatırlatma ayarları (API §32 / §17 eki) için saf yardımcılar — React içermez, birim testlenebilir.
import { z } from "zod";
import { dayOfMonthText } from "@/lib/formatting/dayOfMonth";

export const DUE_DAY_MIN = 1;
export const DUE_DAY_MAX = 28;
export const REMINDER_DAYS_MIN = 0;
export const REMINDER_DAYS_MAX = 10;
export const REMINDER_DAYS_DEFAULT = 3;

const INT_RE = /^\d+$/;

/** Form şeması: son ödeme günü boş (kapalı) ya da 1–28; hatırlatma 0–10 gün (zorunlu). Değerler metin. */
export const paymentReminderSchema = z.object({
  paymentDueDay: z
    .string()
    .trim()
    .refine((v) => v === "" || INT_RE.test(v), "Tam sayı girin ya da boş bırakın.")
    .refine((v) => v === "" || !INT_RE.test(v) || (Number(v) >= DUE_DAY_MIN && Number(v) <= DUE_DAY_MAX), `Son ödeme günü ${DUE_DAY_MIN}–${DUE_DAY_MAX} arasında olmalıdır.`),
  reminderDaysBefore: z
    .string()
    .trim()
    .refine((v) => v !== "", "Gün sayısı zorunludur.")
    .refine((v) => v === "" || INT_RE.test(v), "Tam sayı girin.")
    .refine(
      (v) => v === "" || !INT_RE.test(v) || (Number(v) >= REMINDER_DAYS_MIN && Number(v) <= REMINDER_DAYS_MAX),
      `${REMINDER_DAYS_MIN}–${REMINDER_DAYS_MAX} gün arasında olmalıdır.`
    ),
});

function toIntOrNull(value) {
  if (value === null || value === undefined || value === "") return null;
  const n = Number(value);
  return Number.isInteger(n) ? n : null;
}

/** API ayar yanıtı → form değerleri. `paymentDueDay` null → "" (kapalı); hatırlatma yoksa varsayılan 3. */
export function reminderSettingsToForm(settings) {
  const due = toIntOrNull(settings?.paymentDueDay);
  const before = toIntOrNull(settings?.reminderDaysBefore);
  return {
    paymentDueDay: due && due > 0 ? String(due) : "",
    reminderDaysBefore: String(before ?? REMINDER_DAYS_DEFAULT),
  };
}

/**
 * Yarı-kısmi PATCH gövdesi (yalnız değişenler). Son ödeme günü boşaltılırsa `paymentDueDay: 0` gönderilir
 * (§32: 0 → null saklanır, otomatik hatırlatmalar kapanır). Değer yoksa/değişmediyse alan gönderilmez.
 */
export function buildReminderPatch(values, original) {
  const patch = {};
  if (values?.paymentDueDay !== undefined) {
    const next = toIntOrNull(String(values.paymentDueDay).trim());
    const prevRaw = toIntOrNull(original?.paymentDueDay);
    const prev = prevRaw && prevRaw > 0 ? prevRaw : null;
    if (next === null || next === 0) {
      if (prev !== null) patch.paymentDueDay = 0;
    } else if (next !== prev) {
      patch.paymentDueDay = next;
    }
  }
  if (values?.reminderDaysBefore !== undefined && String(values.reminderDaysBefore).trim() !== "") {
    const next = toIntOrNull(String(values.reminderDaysBefore).trim());
    const prev = toIntOrNull(original?.reminderDaysBefore) ?? REMINDER_DAYS_DEFAULT;
    // Sunucu hiç değer döndürmediyse (eski yanıt) ilk kayıtta gönder.
    if (next !== null && (next !== prev || original?.reminderDaysBefore == null)) patch.reminderDaysBefore = next;
  }
  return patch;
}


export { dayOfMonthText };

/** Ayarın kısa özeti (form üstü bilgi satırı). */
export function reminderSummary(settings) {
  const due = toIntOrNull(settings?.paymentDueDay);
  if (!due || due <= 0) return "Kapalı — son ödeme günü tanımlı değil.";
  const before = toIntOrNull(settings?.reminderDaysBefore) ?? REMINDER_DAYS_DEFAULT;
  const upcoming = before === 0 ? "son ödeme günü" : `son ödeme gününden ${before} gün önce`;
  return `Açık — her ayın ${dayOfMonthText(due)} son ödeme günü; hatırlatma ${upcoming} başlar.`;
}
