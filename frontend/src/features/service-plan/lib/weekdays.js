/**
 * Hafta günü yardımcıları (saf, birim testli). API `weekdays`: ["MONDAY", …, "SUNDAY"] (Java DayOfWeek).
 */

export const WEEKDAYS = ["MONDAY", "TUESDAY", "WEDNESDAY", "THURSDAY", "FRIDAY", "SATURDAY", "SUNDAY"];
export const WORKDAYS = WEEKDAYS.slice(0, 5);

export const WEEKDAY_SHORT = {
  MONDAY: "Pzt",
  TUESDAY: "Sal",
  WEDNESDAY: "Çar",
  THURSDAY: "Per",
  FRIDAY: "Cum",
  SATURDAY: "Cmt",
  SUNDAY: "Paz",
};

export const WEEKDAY_LONG = {
  MONDAY: "Pazartesi",
  TUESDAY: "Salı",
  WEDNESDAY: "Çarşamba",
  THURSDAY: "Perşembe",
  FRIDAY: "Cuma",
  SATURDAY: "Cumartesi",
  SUNDAY: "Pazar",
};

/** Geçerli günleri haftanın sırasına dizer, tekrarları ve bilinmeyenleri atar. */
export function sortWeekdays(days) {
  const set = new Set(days ?? []);
  return WEEKDAYS.filter((d) => set.has(d));
}

/** Gün kümesine bir günü ekler/çıkarır; sonuç haftanın sırasında. */
export function toggleWeekday(days, day) {
  const set = new Set(days ?? []);
  if (set.has(day)) set.delete(day);
  else set.add(day);
  return sortWeekdays([...set]);
}

/** İki gün listesi aynı kümeyi mi gösteriyor (sıra önemsiz)? */
export function sameWeekdays(a, b) {
  const x = sortWeekdays(a);
  const y = sortWeekdays(b);
  return x.length === y.length && x.every((d, i) => d === y[i]);
}

/**
 * Kısa metin: 7 gün → "Her gün"; ardışık ≥3 günlük blok → "Pzt–Cum"; diğerleri virgülle
 * ("Pzt, Çar, Cum" / "Pzt–Çar, Cmt"). Boş → "—".
 */
export function formatWeekdays(days) {
  const sorted = sortWeekdays(days);
  if (!sorted.length) return "—";
  if (sorted.length === 7) return "Her gün";
  const idx = sorted.map((d) => WEEKDAYS.indexOf(d));
  const parts = [];
  let start = 0;
  for (let i = 1; i <= idx.length; i += 1) {
    if (i === idx.length || idx[i] !== idx[i - 1] + 1) {
      const run = sorted.slice(start, i);
      if (run.length >= 3) parts.push(`${WEEKDAY_SHORT[run[0]]}–${WEEKDAY_SHORT[run[run.length - 1]]}`);
      else parts.push(...run.map((d) => WEEKDAY_SHORT[d]));
      start = i;
    }
  }
  return parts.join(", ");
}

/** "YYYY-MM-DD" → DayOfWeek adı (takvim yanıtında `weekday` yoksa yedek). */
export function weekdayOfISO(iso) {
  const d = new Date(`${iso}T12:00:00Z`);
  if (Number.isNaN(d.getTime())) return null;
  return WEEKDAYS[(d.getUTCDay() + 6) % 7];
}
