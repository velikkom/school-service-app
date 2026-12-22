// Yönetici raporları (API §31) için saf yardımcılar — React içermez, birim testlenebilir.
import { todayISO } from "@/lib/formatting/date";
import { labelOf } from "@/lib/formatting/labels";
import { toQueryString } from "@/lib/http/queryString";

/** §31: zamanında = gecikme ≤ 5 dk; geç = > 5 dk. */
export const ON_TIME_THRESHOLD_MINUTES = 5;
/** §31: aralık en çok 366 gün. */
export const MAX_RANGE_DAYS = 366;

/** Rapor türü → backend yolu (BFF `/api` öneki olmadan). */
export const REPORT_PATHS = {
  attendance: "/reports/attendance",
  punctuality: "/reports/punctuality",
  occupancy: "/reports/occupancy",
  monthly: "/reports/monthly-summary",
};

/** Her rapor türünün kabul ettiği sorgu parametreleri (fazlası gönderilmez). */
const REPORT_PARAMS = {
  attendance: ["from", "to", "schoolId", "routeId"],
  punctuality: ["from", "to", "routeId", "driverId"],
  occupancy: ["from", "to", "routeId"],
  monthly: ["month"],
};

function daysInMonth(year, month) {
  return new Date(Date.UTC(year, month, 0)).getUTCDate();
}

/** Europe/Istanbul'a göre bu ay, "YYYY-MM". */
export function currentMonth(now = new Date()) {
  return todayISO(now).slice(0, 7);
}

/** "YYYY-MM" geçerli mi (01–12)? */
export function isValidMonth(month) {
  if (typeof month !== "string" || !/^\d{4}-\d{2}$/.test(month)) return false;
  const m = Number(month.slice(5, 7));
  return m >= 1 && m <= 12;
}

/** "YYYY-MM" → { from: ayın 1'i, to: ayın son günü }. Geçersizse null. */
export function monthRange(month) {
  if (!isValidMonth(month)) return null;
  const y = Number(month.slice(0, 4));
  const m = Number(month.slice(5, 7));
  return { from: `${month}-01`, to: `${month}-${String(daysInMonth(y, m)).padStart(2, "0")}` };
}

/** Varsayılan aralık: bu ayın 1'i → bugün (Europe/Istanbul). */
export function defaultMonthRange(now = new Date()) {
  const today = todayISO(now);
  return { from: `${today.slice(0, 8)}01`, to: today };
}

/** İki "YYYY-MM-DD" arası gün sayısı (dahil). Geçersizse NaN. */
export function rangeDays(from, to) {
  const a = Date.parse(`${from}T12:00:00Z`);
  const b = Date.parse(`${to}T12:00:00Z`);
  if (Number.isNaN(a) || Number.isNaN(b)) return NaN;
  return Math.round((b - a) / 86_400_000) + 1;
}

/** Aralık doğrulaması (§31 kuralları): hata metni ya da null. */
/** "YYYY-MM-DD" gerçek bir takvim günü mü (2026-02-30 gibi taşan tarihler geçersiz). */
export function isValidIsoDate(value) {
  if (typeof value !== "string" || !/^\d{4}-\d{2}-\d{2}$/.test(value)) return false;
  const d = new Date(`${value}T12:00:00Z`);
  return !Number.isNaN(d.getTime()) && d.toISOString().slice(0, 10) === value;
}

export function validateRange(from, to) {
  if (!from || !to) return "Başlangıç ve bitiş tarihi gerekli.";
  if (!isValidIsoDate(from) || !isValidIsoDate(to)) return "Geçerli bir tarih girin.";
  const days = rangeDays(from, to);
  if (Number.isNaN(days)) return "Geçerli bir tarih girin.";
  if (from > to) return "Başlangıç tarihi bitişten sonra olamaz.";
  if (days > MAX_RANGE_DAYS) return `Aralık en çok ${MAX_RANGE_DAYS} gün olabilir.`;
  return null;
}

/**
 * Rapor isteği yolu: yalnız o türün parametreleri, boşlar atılır; `format` verilirse eklenir (ör. "csv").
 * @returns {string} örn. "/reports/attendance?from=2026-12-01&to=2026-12-22&format=csv"
 */
export function buildReportPath(kind, params = {}, format) {
  const base = REPORT_PATHS[kind];
  if (!base) throw new Error(`Bilinmeyen rapor türü: ${kind}`);
  const picked = {};
  for (const key of REPORT_PARAMS[kind]) picked[key] = params[key];
  if (format) picked.format = format;
  return `${base}${toQueryString(picked)}`;
}

/** CSV indirmesinde Content-Disposition yoksa kullanılacak ad (§31 adlandırmasıyla aynı). */
export function csvFallbackName(kind, params = {}) {
  if (kind === "monthly") return `rapor-aylik-${params.month ?? ""}.csv`;
  const type = { attendance: "devam", punctuality: "dakiklik", occupancy: "doluluk" }[kind] ?? kind;
  return `rapor-${type}-${params.from ?? ""}_${params.to ?? ""}.csv`;
}

function toNumber(value) {
  if (value === null || value === undefined || value === "") return null;
  const n = typeof value === "number" ? value : Number(value);
  return Number.isFinite(n) ? n : null;
}

const decimalFormatter = (digits) => new Intl.NumberFormat("tr-TR", { minimumFractionDigits: 0, maximumFractionDigits: digits });

/** Sayı → tr-TR ("12,5"); boş/geçersiz → "—". */
export function formatNumber(value, digits = 1) {
  const n = toNumber(value);
  return n === null ? "—" : decimalFormatter(digits).format(n);
}

/** Oran (0–1) → "%12,5". Boş → "—". */
export function formatRatio(ratio, digits = 1) {
  const n = toNumber(ratio);
  return n === null ? "—" : `%${decimalFormatter(digits).format(n * 100)}`;
}

/** Yüzde (0–100+, ör. loadPercent) → "%87". Boş → "—". */
export function formatPercent(percent, digits = 0) {
  const n = toNumber(percent);
  return n === null ? "—" : `%${decimalFormatter(digits).format(n)}`;
}

/** Çubuk genişliği için 0–100 aralığına sıkıştırılmış yüzde (null → 0). */
export function barWidth(percent) {
  const n = toNumber(percent);
  if (n === null) return 0;
  return Math.max(0, Math.min(100, n));
}

/** Doluluk tonu: ≥ 100 dolu (danger), ≥ 85 yüksek (warn), diğer ok; kapasite yoksa none. */
export function loadTone(loadPercent) {
  const n = toNumber(loadPercent);
  if (n === null) return "none";
  if (n >= 100) return "danger";
  if (n >= 85) return "warn";
  return "ok";
}

/** Devamsızlık oranı tonu (0–1): ≥ 0,2 danger, ≥ 0,1 warn, diğer ok. */
export function absenceTone(absenceRate) {
  const n = toNumber(absenceRate);
  if (n === null) return "none";
  if (n >= 0.2) return "danger";
  if (n >= 0.1) return "warn";
  return "ok";
}

/** Gecikme durumu: "onTime" (≤ 5 dk, erken dahil), "late" (> 5 dk), "none" (hesaplanamadı). */
export function delayStatus(delayMinutes) {
  const n = toNumber(delayMinutes);
  if (n === null) return "none";
  return n > ON_TIME_THRESHOLD_MINUTES ? "late" : "onTime";
}

/** Gecikme metni: 7 → "+7 dk", -3 → "3 dk erken", 0 → "0 dk", null → "—". Ondalık 1 basamak. */
export function formatDelay(delayMinutes) {
  const n = toNumber(delayMinutes);
  if (n === null) return "—";
  const abs = decimalFormatter(1).format(Math.abs(n));
  if (n < 0) return `${abs} dk erken`;
  if (n === 0) return "0 dk";
  return `+${abs} dk`;
}

/** Gecikme durumunun Türkçe etiketi. */
export function delayLabel(delayMinutes) {
  return { onTime: "Zamanında", late: "Geç", none: "Hesaplanamadı" }[delayStatus(delayMinutes)];
}

/** "08:05:00" | "08:05" → "08:05"; boş → "—". */
export function formatHm(value) {
  if (!value) return "—";
  return String(value).slice(0, 5);
}

/** Zamanında oranı: onTime / (onTime + late), hesaplanamazsa null. */
export function onTimeRatio(onTime, late) {
  const a = toNumber(onTime) ?? 0;
  const b = toNumber(late) ?? 0;
  return a + b > 0 ? a / (a + b) : null;
}

/** Zamanında oranı tonu (0–1): ≥ 0,9 ok, ≥ 0,75 warn, diğer danger; null → none. */
export function onTimeTone(ratio) {
  const n = toNumber(ratio);
  if (n === null) return "none";
  if (n >= 0.9) return "ok";
  if (n >= 0.75) return "warn";
  return "danger";
}

/** Yön kısa etiketi (Toplama / Dağıtım); boşsa "—". */
export function directionText(direction) {
  if (!direction) return "—";
  const e = labelOf("direction", direction);
  return e.short ?? e.label;
}

/** Doluluk özeti: güzergâh sayısı, toplam atanan, kapasitesi bilinenlerde genel doluluk %, %85+ sayısı. */
export function occupancySummary(routes = []) {
  const withCap = routes.filter((r) => toNumber(r.capacity) !== null);
  const assigned = routes.reduce((s, r) => s + (toNumber(r.assigned) ?? 0), 0);
  const capacity = withCap.reduce((s, r) => s + (toNumber(r.capacity) ?? 0), 0);
  const assignedWithCap = withCap.reduce((s, r) => s + (toNumber(r.assigned) ?? 0), 0);
  return {
    routes: routes.length,
    assigned,
    overall: capacity > 0 ? Math.round((assignedWithCap / capacity) * 100) : null,
    high: routes.filter((r) => ["warn", "danger"].includes(loadTone(r.loadPercent))).length,
    unknown: routes.length - withCap.length,
  };
}
