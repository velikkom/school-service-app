import { CATEGORY_META, NOTIFICATION_CATEGORIES, normalizeCategory } from "@/features/notifications/lib/categoryMeta";

/**
 * `GET /api/notification-preferences` listesini ekrana hazırlar (API §29): §28 kategori sırası, `OTHER`
 * ve bilinmeyenler hariç, etiket/simge eklenmiş. `locked` kategori (OPERATIONS) her zaman açık gösterilir.
 */
export function toPreferenceRows(list) {
  const byCategory = new Map();
  for (const item of Array.isArray(list) ? list : []) {
    const c = normalizeCategory(item?.category);
    if (c === "OTHER" || item?.category !== c) continue;
    byCategory.set(c, item);
  }
  return NOTIFICATION_CATEGORIES.filter((c) => byCategory.has(c)).map((c) => {
    const item = byCategory.get(c);
    const locked = item.locked === true;
    return {
      category: c,
      label: CATEGORY_META[c].label,
      icon: CATEGORY_META[c].icon,
      tone: CATEGORY_META[c].tone,
      locked,
      pushEnabled: locked ? true : item.pushEnabled !== false,
    };
  });
}

/** Tek kategori değişikliğini mevcut listeye uygular (iyimser güncelleme). Kilitli kategori değişmez. */
export function applyPreferenceChange(list, category, pushEnabled) {
  return (Array.isArray(list) ? list : []).map((item) =>
    item?.category === category && item.locked !== true ? { ...item, pushEnabled: Boolean(pushEnabled) } : item,
  );
}
