const ONES_SUFFIX = ["", "i", "si", "ü", "ü", "i", "sı", "si", "i", "u"];
const TENS_SUFFIX = { 1: "u", 2: "si", 3: "u" };

/** Ayın günü + Türkçe iyelik eki: 1 → "1'i", 10 → "10'u", 20 → "20'si", 28 → "28'i". */
export function dayOfMonthText(day) {
  const n = Number(day);
  if (!Number.isInteger(n) || n <= 0) return String(day ?? "");
  const ones = n % 10;
  const suffix = ones ? ONES_SUFFIX[ones] : TENS_SUFFIX[Math.floor(n / 10) % 10] ?? "i";
  return `${n}'${suffix}`;
}
