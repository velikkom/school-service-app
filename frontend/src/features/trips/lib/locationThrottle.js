/**
 * Şoför konum paylaşımı (Sprint 5) için saf yardımcılar: gönderim kısıtı, mesafe, çevrimdışı kuyruk ve
 * hatırlanan paylaşım durumu. React'e bağlı değildir; birim testleri doğrudan bu modülü çağırır.
 *
 * Nokta biçimi (API §16): { lat, lng, recordedAt } — recordedAt ISO-8601 metni.
 * Konum biçimi (fix): { lat, lng, accuracy } — accuracy metre (yoksa null/undefined).
 */

export const MIN_INTERVAL_MS = 5_000;
export const MAX_INTERVAL_MS = 15_000;
export const MIN_DISTANCE_M = 30;
export const MAX_ACCURACY_M = 100;
export const BAD_FIX_WINDOW_MS = 60_000;
export const QUEUE_MAX = 500;
export const BATCH_SIZE = 100;

const EARTH_RADIUS_M = 6_371_000;
const toRad = (deg) => (deg * Math.PI) / 180;

/** İki nokta arası büyük daire mesafesi (metre). a, b: { lat, lng }. */
export function haversineMeters(a, b) {
  const dLat = toRad(b.lat - a.lat);
  const dLng = toRad(b.lng - a.lng);
  const h = Math.sin(dLat / 2) ** 2 + Math.cos(toRad(a.lat)) * Math.cos(toRad(b.lat)) * Math.sin(dLng / 2) ** 2;
  return 2 * EARTH_RADIUS_M * Math.asin(Math.min(1, Math.sqrt(h)));
}

/** Doğruluk yeterli mi? accuracy bilinmiyorsa kabul edilir. */
export function isAccurateFix(fix) {
  const acc = fix?.accuracy;
  return acc == null || !Number.isFinite(acc) || acc <= MAX_ACCURACY_M;
}

/**
 * Bu konum gönderilmeli mi?
 * @param {{ lat: number, lng: number, at: number } | null} prevSent son gönderilen (kuyruğa alınan dahil) nokta; at = ms
 * @param {{ lat: number, lng: number, accuracy?: number|null }} fix yeni konum
 * @param {number} now ms (Date.now())
 * Kural: doğruluk > 100 m ise hayır; önceki yoksa evet; ≥15 sn geçtiyse evet; ≥5 sn ve ≥30 m ise evet.
 */
export function shouldSend(prevSent, fix, now) {
  if (!fix || !isAccurateFix(fix)) return false;
  if (!prevSent) return true;
  const elapsed = now - prevSent.at;
  if (elapsed >= MAX_INTERVAL_MS) return true;
  if (elapsed < MIN_INTERVAL_MS) return false;
  return haversineMeters(prevSent, fix) >= MIN_DISTANCE_M;
}

/**
 * 60 sn boyunca hiç iyi konum gönderilmediyse pencerede görülen en iyi (en düşük accuracy) kötü konum
 * gönderilir. windowStartAt: son gönderim ya da paylaşımın başladığı an (ms).
 */
export function shouldSendFallback(windowStartAt, bestFix, now) {
  return !!bestFix && now - windowStartAt >= BAD_FIX_WINDOW_MS;
}

/** Pencerede tutulan en iyi kötü konumu günceller (düşük accuracy daha iyi). */
export function pickBetterFix(best, fix) {
  if (!best) return fix;
  const a = Number.isFinite(fix?.accuracy) ? fix.accuracy : Infinity;
  const b = Number.isFinite(best?.accuracy) ? best.accuracy : Infinity;
  return a < b ? fix : best;
}

/** Ağ hatası mı (kuyruğa alınmalı)? status 0 = fetch hatası, 5xx = sunucu/ağ geçidi, çevrimdışı. */
export function isNetworkFailure(err, online = true) {
  if (!online) return true;
  const status = err?.status;
  return status === 0 || status == null || status >= 500;
}

/** Diziyi size'lık parçalara böler. */
export function chunk(items, size = BATCH_SIZE) {
  const out = [];
  for (let i = 0; i < items.length; i += size) out.push(items.slice(i, i + size));
  return out;
}

// ---- localStorage ----
//
// Konum kuyruğu oturumdaki kullanıcıya bağlıdır (Sprint 13 F1): anahtar `ssp.locq.<userId>.<tripId>`.
// Aynı telefonda başka kullanıcı girerse önceki kullanıcının kuyruğu okunmaz/gönderilmez; açık çıkışta
// kullanıcının kuyrukları silinir (lib/userQueues.js). Sprint 5–12'nin kullanıcıya bağlı olmayan eski anahtarı
// (`ssp.locq.<tripId>`) kimin olduğu bilinemediği için GÖNDERİLMEZ; görüldüğünde silinir (purgeLegacyQueues).

export const QUEUE_PREFIX = "ssp.locq.";
export const SHARE_PREFIX = "ssp.locshare.";
export const queueKey = (userId, tripId) => `${QUEUE_PREFIX}${userId}.${tripId}`;
export const queueUserPrefix = (userId) => `${QUEUE_PREFIX}${userId}.`;
export const legacyQueueKey = (tripId) => `${QUEUE_PREFIX}${tripId}`;
export const shareKey = (tripId) => `${SHARE_PREFIX}${tripId}`;

const hasScope = (userId, tripId) => userId != null && userId !== "" && tripId != null && tripId !== "";

function defaultStorage() {
  try {
    return typeof window !== "undefined" ? window.localStorage : null;
  } catch {
    return null;
  }
}

const pointId = (p) => `${p.recordedAt}|${p.lat}|${p.lng}`;

function isPoint(p) {
  return p && Number.isFinite(p.lat) && Number.isFinite(p.lng) && typeof p.recordedAt === "string";
}

/** En yeni max nokta kalacak şekilde en eskileri atar. */
export function trimQueue(points, max = QUEUE_MAX) {
  return points.length > max ? points.slice(points.length - max) : points;
}

/** Depodaki anahtarları listeler (erişim hatasında o ana kadar okunanlar). */
function storageKeys(storage) {
  const out = [];
  try {
    for (let i = 0; i < storage.length; i += 1) {
      const k = storage.key(i);
      if (k) out.push(k);
    }
  } catch {
    // yok say
  }
  return out;
}

/**
 * Kullanıcıya bağlı olmayan eski konum kuyruklarını (`ssp.locq.<tripId>`, tek parça) siler; gönderilmez.
 * Silinen anahtar sayısını döner.
 */
export function purgeLegacyQueues(storage = defaultStorage()) {
  if (!storage) return 0;
  let n = 0;
  for (const k of storageKeys(storage)) {
    if (!k.startsWith(QUEUE_PREFIX)) continue;
    if (k.slice(QUEUE_PREFIX.length).includes(".")) continue; // yeni biçim: <userId>.<tripId>
    try {
      storage.removeItem(k);
      n += 1;
    } catch {
      // yok say
    }
  }
  return n;
}

/** Kullanıcının bu sefer kuyruğunu okur; kullanıcı/sefer yoksa ya da bozuk/eksik veri boş dizi döner. */
export function readQueue(userId, tripId, storage = defaultStorage()) {
  if (!storage || !hasScope(userId, tripId)) return [];
  try {
    const parsed = JSON.parse(storage.getItem(queueKey(userId, tripId)) || "[]");
    return Array.isArray(parsed) ? parsed.filter(isPoint) : [];
  } catch {
    return [];
  }
}

/** Kuyruğu yazar (en çok QUEUE_MAX); boşsa anahtarı siler. Kullanıcı yoksa yazılmaz. */
export function writeQueue(userId, tripId, points, storage = defaultStorage()) {
  if (!storage || !hasScope(userId, tripId)) return;
  try {
    if (!points.length) storage.removeItem(queueKey(userId, tripId));
    else storage.setItem(queueKey(userId, tripId), JSON.stringify(trimQueue(points)));
  } catch {
    // Kota/erişim hatası: kuyruk kaybedilir, paylaşım sürer.
  }
}

/** Noktayı kuyruğa ekler; yeni uzunluğu döner (kullanıcı yoksa kuyruğa alınmaz → 0). */
export function enqueuePoint(userId, tripId, point, storage = defaultStorage()) {
  if (!storage || !hasScope(userId, tripId)) return 0;
  const next = trimQueue([...readQueue(userId, tripId, storage), point]);
  writeQueue(userId, tripId, next, storage);
  return readQueue(userId, tripId, storage).length;
}

/** Gönderilen noktaları kuyruktan çıkarır (recordedAt+lat+lng eşleşmesiyle); kalan uzunluğu döner. */
export function removeFromQueue(userId, tripId, sent, storage = defaultStorage()) {
  const ids = new Set(sent.map(pointId));
  const next = readQueue(userId, tripId, storage).filter((p) => !ids.has(pointId(p)));
  writeQueue(userId, tripId, next, storage);
  return next.length;
}

/**
 * Kuyruktaki tüm noktaların recordedAt'ini restamp(iso) ile yeniden yazar (saat kayması düzeltmesi, F2).
 * Yeni kuyruğu döner.
 */
export function restampQueue(userId, tripId, restamp, storage = defaultStorage()) {
  const next = readQueue(userId, tripId, storage).map((p) => ({ ...p, recordedAt: restamp(p.recordedAt) }));
  writeQueue(userId, tripId, next, storage);
  return next;
}

export function clearQueue(userId, tripId, storage = defaultStorage()) {
  writeQueue(userId, tripId, [], storage);
}

/** Kullanıcının tüm konum kuyruklarını siler (açık çıkış). */
export function clearUserQueues(userId, storage = defaultStorage()) {
  if (!storage || userId == null || userId === "") return;
  const prefix = queueUserPrefix(userId);
  for (const k of storageKeys(storage)) {
    if (!k.startsWith(prefix)) continue;
    try {
      storage.removeItem(k);
    } catch {
      // yok say
    }
  }
}

/** Hatırlanan tüm paylaşım tercihlerini siler (açık çıkış; sonraki kullanıcıda otomatik başlamasın). */
export function forgetAllShares(storage = defaultStorage()) {
  if (!storage) return;
  for (const k of storageKeys(storage)) {
    if (!k.startsWith(SHARE_PREFIX)) continue;
    try {
      storage.removeItem(k);
    } catch {
      // yok say
    }
  }
}

export function isShareRemembered(tripId, storage = defaultStorage()) {
  try {
    return storage?.getItem(shareKey(tripId)) === "1";
  } catch {
    return false;
  }
}

export function rememberShare(tripId, storage = defaultStorage()) {
  try {
    storage?.setItem(shareKey(tripId), "1");
  } catch {
    // yok say
  }
}

export function forgetShare(tripId, storage = defaultStorage()) {
  try {
    storage?.removeItem(shareKey(tripId));
  } catch {
    // yok say
  }
}
