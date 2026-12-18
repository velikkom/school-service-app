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

export const queueKey = (tripId) => `ssp.locq.${tripId}`;
export const shareKey = (tripId) => `ssp.locshare.${tripId}`;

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

/** Sefer kuyruğunu okur; bozuk/eksik veri boş dizi döner. */
export function readQueue(tripId, storage = defaultStorage()) {
  if (!storage) return [];
  try {
    const parsed = JSON.parse(storage.getItem(queueKey(tripId)) || "[]");
    return Array.isArray(parsed) ? parsed.filter(isPoint) : [];
  } catch {
    return [];
  }
}

/** Kuyruğu yazar (en çok QUEUE_MAX); boşsa anahtarı siler. */
export function writeQueue(tripId, points, storage = defaultStorage()) {
  if (!storage) return;
  try {
    if (!points.length) storage.removeItem(queueKey(tripId));
    else storage.setItem(queueKey(tripId), JSON.stringify(trimQueue(points)));
  } catch {
    // Kota/erişim hatası: kuyruk kaybedilir, paylaşım sürer.
  }
}

/** Noktayı kuyruğa ekler; yeni uzunluğu döner. */
export function enqueuePoint(tripId, point, storage = defaultStorage()) {
  const next = trimQueue([...readQueue(tripId, storage), point]);
  writeQueue(tripId, next, storage);
  return next.length;
}

/** Gönderilen noktaları kuyruktan çıkarır (recordedAt+lat+lng eşleşmesiyle); kalan uzunluğu döner. */
export function removeFromQueue(tripId, sent, storage = defaultStorage()) {
  const ids = new Set(sent.map(pointId));
  const next = readQueue(tripId, storage).filter((p) => !ids.has(pointId(p)));
  writeQueue(tripId, next, storage);
  return next.length;
}

export function clearQueue(tripId, storage = defaultStorage()) {
  writeQueue(tripId, [], storage);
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
