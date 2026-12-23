/**
 * Aylık takvim yardımcıları (saf, birim testli). Yanıt biçimi: API §33 "Aylık takvim".
 */
import { todayISO } from "@/lib/formatting/date";
import { WEEKDAY_SHORT, weekdayOfISO } from "./weekdays";

const MONTH_RE = /^(\d{4})-(\d{2})$/;

/** Europe/Istanbul'a göre bu ay, "YYYY-MM". */
export function currentMonth(now = new Date()) {
  return todayISO(now).slice(0, 7);
}

/** "YYYY-MM" geçerli mi? */
export function isMonth(value) {
  const m = MONTH_RE.exec(String(value ?? ""));
  return Boolean(m) && Number(m[2]) >= 1 && Number(m[2]) <= 12;
}

/** Ay kaydırma: shiftMonth("2026-12", 1) → "2027-01". */
export function shiftMonth(month, delta) {
  const m = MONTH_RE.exec(String(month ?? ""));
  if (!m) return month;
  const total = Number(m[1]) * 12 + (Number(m[2]) - 1) + delta;
  const y = Math.floor(total / 12);
  const mm = (total % 12) + 1;
  return `${String(y).padStart(4, "0")}-${String(mm).padStart(2, "0")}`;
}

/** Gün başlığı: { date, day: 7, weekdayShort: "Pzt", weekend, holiday } */
export function dayHeader(day) {
  const weekday = day?.weekday ?? weekdayOfISO(day?.date);
  return {
    date: day?.date,
    day: Number(String(day?.date ?? "").slice(8, 10)) || null,
    weekday,
    weekdayShort: WEEKDAY_SHORT[weekday] ?? "",
    weekend: weekday === "SATURDAY" || weekday === "SUNDAY",
    holiday: day?.holiday ?? null,
  };
}

/** Bir güzergâh satırının hücrelerini tarihe göre gruplar (ikili öğretimde bir günde birden çok hücre olabilir). */
export function cellsByDate(cells) {
  const map = new Map();
  for (const c of cells ?? []) {
    if (!c?.date) continue;
    if (!map.has(c.date)) map.set(c.date, []);
    map.get(c.date).push(c);
  }
  return map;
}

/** Gösterilecek hücreler: NONE yalnız o günde başka hücre yoksa anlamlıdır; liste NONE'ları atar. */
export function visibleCells(cells) {
  return (cells ?? []).filter((c) => c && c.kind !== "NONE");
}

/**
 * Hücre sınıfı (stil + metin için):
 * - "none"      : boş gün
 * - "projected" : plandan öngörülen, henüz sefer yok (ufuk dışı)
 * - "cancelled" : iptal edilmiş sefer
 * - "modified"  : plana bağlı, o gün elle değiştirilmiş sefer
 * - "manual"    : plana bağlı olmayan (elle açılmış) sefer
 * - "plan"      : plandan üretilmiş, değiştirilmemiş sefer
 */
export function classifyCell(cell) {
  if (!cell || cell.kind === "NONE") return "none";
  if (cell.kind === "PROJECTED") return "projected";
  if (cell.status === "CANCELLED") return "cancelled";
  if (cell.servicePlanId == null) return "manual";
  if (cell.manuallyModified) return "modified";
  return "plan";
}

export const CELL_KIND_LABELS = {
  none: "Sefer yok",
  projected: "Plandan öngörülen (henüz oluşturulmadı)",
  cancelled: "İptal edildi",
  modified: "Bu gün değiştirildi",
  manual: "Plan dışı sefer",
  plan: "Plandan oluşturuldu",
};

/** Toplu seçim/değişiklik yalnız planlı (PLANNED) gerçek seferlerde anlamlıdır. */
export function isSelectableCell(cell) {
  return Boolean(cell) && cell.kind === "TRIP" && cell.tripId != null && cell.status === "PLANNED";
}

/** "Emre Çelik" → "Emre Ç."; tek kelime aynen; boş → "". */
export function shortName(fullName) {
  const parts = String(fullName ?? "").trim().split(/\s+/).filter(Boolean);
  if (!parts.length) return "";
  if (parts.length === 1) return parts[0];
  const last = parts[parts.length - 1];
  return `${parts[0]} ${last[0].toLocaleUpperCase("tr")}.`;
}

/** Hücrenin erişilebilir/ipucu metni. */
export function cellTitle(cell, routeName) {
  const kind = classifyCell(cell);
  if (kind === "none") return `${routeName ?? ""} · ${cell?.date ?? ""}: ${CELL_KIND_LABELS.none}`;
  const time = cell.plannedStartTime ? String(cell.plannedStartTime).slice(0, 5) : null;
  const bits = [
    CELL_KIND_LABELS[kind],
    time && `çıkış ${time}`,
    cell.driverFullName && `şoför ${cell.driverFullName}`,
    cell.vehiclePlate && `araç ${cell.vehiclePlate}`,
    cell.hostessFullName ? `hostes ${cell.hostessFullName}` : "hostes yok",
  ].filter(Boolean);
  return `${routeName ?? ""} · ${cell.date}: ${bits.join(", ")}`;
}

/** Ayın gün başlıklarını, verilen ayın tüm hücrelerini içeren bir dizi olarak döndürür (mobil liste için). */
export function routeDays(days, route) {
  const byDate = cellsByDate(route?.cells);
  return (days ?? []).map((d) => ({ ...dayHeader(d), cells: visibleCells(byDate.get(d.date)) }));
}

/** Seçili hücre kimliklerinden takvimde hâlâ seçilebilir olanları süzer (ay değişince/yenilenince). */
export function pruneSelection(selectedIds, calendar) {
  const valid = new Set();
  for (const r of calendar?.routes ?? []) for (const c of r.cells ?? []) if (isSelectableCell(c)) valid.add(c.tripId);
  return [...(selectedIds ?? [])].filter((id) => valid.has(id));
}

/** tripId → { routeName, direction, date } (toplu işlem sonucunda atlanan seferleri adlandırmak için). */
export function tripIndex(calendar) {
  const map = new Map();
  for (const r of calendar?.routes ?? []) {
    for (const c of r.cells ?? []) {
      if (c?.tripId != null) map.set(c.tripId, { routeName: r.routeName, direction: r.direction, date: c.date });
    }
  }
  return map;
}
