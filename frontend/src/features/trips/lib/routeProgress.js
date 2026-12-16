/**
 * Güzergâh ilerlemesi (V22) — saf yardımcı, birim testli. Toplamada (MORNING) öğrenci binmemişse (NONE), Dağıtımda
 * (AFTERNOON) indirilmemişse (DROPPED_OFF/ABSENT dışı) durak "bekliyor" sayılır. Sıradaki durak: sıraya göre ilk
 * bekleyen öğrencisi olan durak. Roster yoksa ilk durak.
 */
export function pendingAt(direction, status) {
  if (status === "ABSENT") return false;
  return direction === "AFTERNOON" ? status !== "DROPPED_OFF" : status === "NONE" || status == null;
}

export function nextStop(stops, roster, direction) {
  const ordered = [...(stops ?? [])].sort((a, b) => a.sequenceNo - b.sequenceNo);
  if (!roster?.length) return ordered[0] ?? null;
  const waiting = new Set(roster.filter((r) => pendingAt(direction, r.status)).map((r) => r.stopId));
  return ordered.find((s) => waiting.has(s.id)) ?? null;
}

/** Durak id → roster satırları (haritadaki durak kartı için). */
export function rosterByStop(roster) {
  const map = new Map();
  for (const r of roster ?? []) {
    if (!map.has(r.stopId)) map.set(r.stopId, []);
    map.get(r.stopId).push(r);
  }
  return map;
}
