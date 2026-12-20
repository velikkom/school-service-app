/**
 * Sprint 7 otomatik atama önerisi — saf yardımcılar (API §8 "Otomatik atama önerisi").
 * Öneri satırı: { studentId, fullName, schoolName, district, neighborhood, hasAddress, hasLocation,
 *   best: Candidate | null, alternatives: Candidate[], note? }
 * Candidate: { routeId, routeName, basis: "DISTANCE" | "NEIGHBORHOOD", distanceMeters?, sameNeighborhoodCount?,
 *   nearestStopName?, load, capacity? }
 */

/** Konum yokken panoda/öneride gösterilen açıklama. */
export const NO_LOCATION_HINT = "Haritada ev konumu girilmemiş; öneri mahalleye göre yapılır.";

/** Mesafe: 1 km altı 10 m'ye yuvarlanır ("350 m"), üstü bir ondalıkla km ("1,2 km"). */
export function formatDistance(meters) {
  if (meters == null || Number.isNaN(Number(meters))) return "";
  const m = Number(meters);
  if (m < 1000) return `${Math.max(0, Math.round(m / 10) * 10)} m`;
  return `${(m / 1000).toLocaleString("tr-TR", { maximumFractionDigits: 1 })} km`;
}

/** Önerinin gerekçesi: "En yakın durak 350 m · Çamlık Sitesi kapısı" / "Aynı mahalleden 4 öğrenci". */
export function suggestionReason(c) {
  if (!c) return "";
  if (c.basis === "DISTANCE") {
    const dist = formatDistance(c.distanceMeters);
    return [`En yakın durak${dist ? ` ${dist}` : ""}`, c.nearestStopName].filter(Boolean).join(" · ");
  }
  if (c.basis === "NEIGHBORHOOD") return `Aynı mahalleden ${c.sameNeighborhoodCount ?? 0} öğrenci`;
  return "";
}

/** Doluluk: kapasite biliniyorsa "12/16", değilse "12". */
export function loadText(c) {
  if (!c) return "";
  const load = c.load ?? 0;
  return c.capacity != null ? `${load}/${c.capacity}` : String(load);
}

/** Satırın seçilebilir güzergâhları: önce `best`, sonra alternatifler (aynı güzergâh bir kez). */
export function candidatesOf(row) {
  const seen = new Set();
  return [row?.best, ...(row?.alternatives ?? [])].filter((c) => {
    if (!c || c.routeId == null || seen.has(c.routeId)) return false;
    seen.add(c.routeId);
    return true;
  });
}

/** Dropdown seçenekleri: etiket güzergâh adı + gerekçe. */
export function candidateOptions(row) {
  return candidatesOf(row).map((c) => ({ value: c.routeId, label: `${c.routeName} · ${suggestionReason(c)}`, candidate: c }));
}

/** Öneri satırlarını ayırır: önerisi olanlar / olmayanlar. */
export function splitSuggestions(rows = []) {
  const withBest = [];
  const without = [];
  rows.forEach((r) => (r.best ? withBest : without).push(r));
  return { withBest, without };
}

/** Öğrencinin seçili güzergâhı: kullanıcı değiştirdiyse o, yoksa `best`. */
export function chosenRouteId(row, overrides = {}) {
  return overrides[row.studentId] ?? row.best?.routeId ?? null;
}

/**
 * Seçili satırları güzergâha göre gruplar (güzergâh başına bir `POST /bulk`).
 * → [{ routeId, routeName, students: [{ studentId, fullName }] }] — ilk görülen sırayla.
 */
export function groupByRoute(rows, overrides = {}, isSelected = () => true) {
  const groups = new Map();
  rows.forEach((r) => {
    if (!r.best || !isSelected(r)) return;
    const routeId = chosenRouteId(r, overrides);
    if (routeId == null) return;
    const c = candidatesOf(r).find((x) => x.routeId === routeId);
    if (!groups.has(routeId)) groups.set(routeId, { routeId, routeName: c?.routeName ?? "", students: [] });
    groups.get(routeId).students.push({ studentId: r.studentId, fullName: r.fullName });
  });
  return [...groups.values()];
}

/** Satırın okul + mahalle alt metni. */
export function placeText(row) {
  return [row.schoolName, [row.neighborhood, row.district].filter(Boolean).join(", ")].filter(Boolean).join(" · ");
}
