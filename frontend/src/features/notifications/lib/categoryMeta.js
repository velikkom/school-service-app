/**
 * Bildirim kategorisi → simge, ton ve Türkçe etiket (API §28). Saf modül: React/DOM bağımlılığı yok.
 * Eski kayıtlarda `category` yoksa veya bilinmiyorsa `OTHER` kabul edilir.
 */

export const NOTIFICATION_CATEGORIES = [
  "TRIP_STATUS",
  "APPROACH",
  "ATTENDANCE",
  "OPERATIONS",
  "REQUESTS",
  "ANNOUNCEMENT",
  "REMINDER",
  "OTHER",
];

/** tone: SCSS modülünde `tone-{tone}` sınıfına karşılık gelir (brand, info, ok, warn, notice, muted). */
export const CATEGORY_META = Object.freeze({
  TRIP_STATUS: { icon: "pi-car", tone: "brand", label: "Sefer durumu" },
  APPROACH: { icon: "pi-map-marker", tone: "info", label: "Yaklaşma" },
  ATTENDANCE: { icon: "pi-user-plus", tone: "ok", label: "Yoklama" },
  OPERATIONS: { icon: "pi-exclamation-triangle", tone: "warn", label: "Operasyon" },
  REQUESTS: { icon: "pi-inbox", tone: "notice", label: "Talepler" },
  ANNOUNCEMENT: { icon: "pi-megaphone", tone: "brand", label: "Duyuru" },
  REMINDER: { icon: "pi-calendar", tone: "info", label: "Hatırlatma" },
  OTHER: { icon: "pi-bell", tone: "muted", label: "Diğer" },
});

/** Bilinmeyen/eksik kategori → "OTHER". */
export function normalizeCategory(category) {
  return typeof category === "string" && Object.prototype.hasOwnProperty.call(CATEGORY_META, category) ? category : "OTHER";
}

export function categoryMeta(category) {
  return CATEGORY_META[normalizeCategory(category)];
}

/**
 * Yalnız uygulama içi yollar izlenir: "/" ile başlamalı, "//" (protokolsüz dış adres) veya "/\" ile
 * başlamamalı, boşluk/kontrol karakteri içermemeli. Geçersizse null.
 */
export function safeInternalLink(link) {
  if (typeof link !== "string") return null;
  const value = link.trim();
  if (!value.startsWith("/") || value.startsWith("//") || value.startsWith("/\\")) return null;
  if (/[\s\u0000-\u001f\u007f]/.test(value)) return null;
  return value;
}

/** Filtre seçenekleri ("ALL" + kategoriler), sayfadaki SelectButton/chip için. */
export function categoryFilterOptions() {
  return [{ value: "ALL", label: "Tüm kategoriler" }].concat(
    NOTIFICATION_CATEGORIES.map((c) => ({ value: c, label: CATEGORY_META[c].label, icon: CATEGORY_META[c].icon })),
  );
}

/** Kategori filtresi: "ALL"/boş → hepsi; aksi halde normalize edilmiş kategori eşleşmesi. */
export function filterByCategory(items, category) {
  const list = Array.isArray(items) ? items : [];
  if (!category || category === "ALL") return list;
  return list.filter((n) => normalizeCategory(n?.category) === category);
}
