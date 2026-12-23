/**
 * Plan/tatil/toplu işlem yanıtlarını kullanıcı özetine çeviren saf yardımcılar (API §33).
 */

const n = (v) => (Array.isArray(v) ? v.length : Number(v) || 0);

/**
 * POST/PATCH/DELETE plan yanıtı. PATCH: `{ plan, updatedTrips, removedTrips, createdTrips, skipped }`. POST ve DELETE
 * için sözleşme yanıt biçimini açıkça vermediğinden düz `ServicePlanResponse` veya boş (204) yanıt da kabul edilir.
 * Sayılar sayı ya da liste olabilir.
 */
export function summarizePlanResult(resp) {
  const r = resp ?? {};
  const hasCounts = ["createdTrips", "updatedTrips", "removedTrips", "skipped"].some((k) => r[k] !== undefined);
  return {
    plan: r.plan ?? (r.id != null ? r : null),
    hasCounts,
    created: n(r.createdTrips),
    updated: n(r.updatedTrips),
    removed: n(r.removedTrips),
    skipped: Array.isArray(r.skipped) ? r.skipped : [],
  };
}

/** POST /service-plans/generate → `{ created, skipped: [{ planId, routeName, date, reason }] }`. */
export function summarizeGenerate(resp) {
  return { created: n(resp?.created), skipped: Array.isArray(resp?.skipped) ? resp.skipped : [] };
}

/** Toplu değişiklik/iptal → `{ doneTripIds, skipped: [{ tripId, reason }] }`. */
export function summarizeBulk(resp) {
  const done = Array.isArray(resp?.doneTripIds) ? resp.doneTripIds : [];
  const skipped = Array.isArray(resp?.skipped) ? resp.skipped : [];
  return { done: done.length, doneTripIds: done, skipped };
}

/** POST /service-holidays → `{ created: [...], skippedDates: [...] }`. */
export function summarizeHolidays(resp) {
  return {
    created: n(resp?.created),
    skippedDates: Array.isArray(resp?.skippedDates) ? resp.skippedDates : [],
  };
}

/** Özet cümlesi: "3 sefer oluşturuldu, 2 güncellendi, 1 kaldırıldı · 1 gün atlandı". */
export function planResultText(s) {
  const parts = [];
  if (s.created) parts.push(`${s.created} sefer oluşturuldu`);
  if (s.updated) parts.push(`${s.updated} sefer güncellendi`);
  if (s.removed) parts.push(`${s.removed} sefer kaldırıldı`);
  const main = parts.length ? parts.join(", ") : "Seferlerde değişiklik olmadı";
  return s.skipped?.length ? `${main} · ${s.skipped.length} gün atlandı` : main;
}
