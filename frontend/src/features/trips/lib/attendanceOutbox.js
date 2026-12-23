/**
 * Bağlantısız yoklama kuyruğu (Sprint 10, API §30) — saf yardımcılar. React'e bağlı değildir; birim testleri
 * doğrudan bu modülü çağırır (depo parametresi `storage` ile sahte bir Storage verilebilir).
 *
 * Akış: şoför/hostes "Bindi/İndi/Gelmedi"ye basınca kayıt önce bu kuyruğa yazılır (tarayıcı localStorage),
 * ekranda hemen "telefonda bekliyor" olarak görünür, sonra sırayla (FIFO) gönderilir. Gönderim mantığı:
 * `attendanceFlush.js`.
 *
 * Depolama anahtarı: `ssp.attq.<userId>.<tripId>` → JSON dizi (en çok OUTBOX_MAX öğe, dizi sırası = gönderim
 * sırası). Anahtar kullanıcıya bağlıdır:
 *  - Açık çıkışta (Çıkış yap) kullanıcının kuyrukları SİLİNİR (Sprint 13 F1; lib/userQueues.js). Oturum
 *    kendiliğinden düşerse (401) silinmez; aynı kullanıcı tekrar girince gönderilir.
 *  - Aynı cihazda başka kullanıcı girerse onun anahtarı farklıdır: önceki kullanıcının kuyruğu okunmaz,
 *    gösterilmez, gönderilmez; yalnızca cihazda durur.
 * Konum kuyruğu (`ssp.locq.<userId>.<tripId>`, Sprint 13'ten beri kullanıcıya bağlı) locationThrottle.js'tedir.
 *
 * Öğe biçimi:
 * {
 *   clientEventId: string (UUID),  type: "BOARDING"|"DROPOFF"|"ABSENCE",
 *   tripId: number, studentId: number, studentName?: string, reason?: string,
 *   recordedAt: string (ISO, dokunma anı),
 *   state: "pending"|"failed",
 *   attempts: number,              // geçici hatayla biten deneme sayısı
 *   nextAttemptAt: number|null,    // ms; geri çekilme (backoff) — bu zamandan önce zorlanmadıkça denenmez
 *   error?: { status: number|null, message: string }, // state "failed" iken sunucu gerekçesi
 *   restamped?: true               // saat kayması nedeniyle recordedAt bir kez yeniden damgalandı (Sprint 13 F2)
 * }
 */

import { serverNow } from "@/lib/time/serverClock";

export const OUTBOX_MAX = 200;
export const OUTBOX_PREFIX = "ssp.attq.";
export const ATTENDANCE_TYPES = ["BOARDING", "DROPOFF", "ABSENCE"];
export const BASE_RETRY_MS = 15_000;
export const MAX_RETRY_MS = 120_000;

/** Yoklama türü → satırın alacağı durum (roster `status`). */
export const STATUS_BY_TYPE = { BOARDING: "BOARDED", DROPOFF: "DROPPED_OFF", ABSENCE: "ABSENT" };
export const TYPE_LABELS = { BOARDING: "Biniş", DROPOFF: "İniş", ABSENCE: "Gelmedi" };

export const outboxKey = (userId, tripId) => `${OUTBOX_PREFIX}${userId}.${tripId}`;
export const userPrefix = (userId) => `${OUTBOX_PREFIX}${userId}.`;

export function defaultStorage() {
  try {
    return typeof window !== "undefined" ? window.localStorage : null;
  } catch {
    return null;
  }
}

// ---- değişiklik bildirimi (aynı sekme) ----
// localStorage'ın `storage` olayı yalnız DİĞER sekmelerde tetiklenir; aynı sekmedeki okuyucular bu küçük
// yayıncıya abone olur. Her yazımdan sonra emitChange çağrılır.
const listeners = new Set();
export function subscribeOutbox(fn) {
  listeners.add(fn);
  return () => listeners.delete(fn);
}
export function emitChange() {
  for (const fn of [...listeners]) {
    try {
      fn();
    } catch {
      // dinleyici hatası diğerlerini engellemez
    }
  }
}

// ---- kimlik ----

/** RFC 4122 v4 UUID. crypto.randomUUID yoksa (eski tarayıcı / güvenli olmayan bağlam) getRandomValues, o da yoksa Math.random. */
export function newClientEventId(cryptoObj = typeof globalThis !== "undefined" ? globalThis.crypto : undefined) {
  try {
    if (cryptoObj && typeof cryptoObj.randomUUID === "function") return cryptoObj.randomUUID();
  } catch {
    // güvenli olmayan bağlamda randomUUID hata verebilir
  }
  const bytes = new Uint8Array(16);
  let filled = false;
  try {
    if (cryptoObj && typeof cryptoObj.getRandomValues === "function") {
      cryptoObj.getRandomValues(bytes);
      filled = true;
    }
  } catch {
    filled = false;
  }
  if (!filled) for (let i = 0; i < 16; i += 1) bytes[i] = Math.floor(Math.random() * 256);
  bytes[6] = (bytes[6] & 0x0f) | 0x40; // sürüm 4
  bytes[8] = (bytes[8] & 0x3f) | 0x80; // varyant
  const hex = [...bytes].map((b) => b.toString(16).padStart(2, "0")).join("");
  return `${hex.slice(0, 8)}-${hex.slice(8, 12)}-${hex.slice(12, 16)}-${hex.slice(16, 20)}-${hex.slice(20)}`;
}

/** Kuyruk öğesi oluşturur. now: ms (varsayılan: sunucu saatine göre şimdi — telefon saati kayık olabilir). */
export function createItem({ type, tripId, studentId, studentName, reason }, { now = serverNow(), cryptoObj } = {}) {
  const item = {
    clientEventId: newClientEventId(cryptoObj),
    type,
    tripId: Number(tripId),
    studentId: Number(studentId),
    recordedAt: new Date(now).toISOString(),
    state: "pending",
    attempts: 0,
    nextAttemptAt: null,
  };
  if (studentName) item.studentName = studentName;
  if (type === "ABSENCE" && reason) item.reason = reason;
  return item;
}

function isItem(x) {
  return (
    x &&
    typeof x.clientEventId === "string" &&
    ATTENDANCE_TYPES.includes(x.type) &&
    Number.isFinite(x.studentId) &&
    typeof x.recordedAt === "string" &&
    (x.state === "pending" || x.state === "failed")
  );
}

// ---- okuma / yazma ----

/** Ham JSON metnini öğe dizisine çevirir; bozuk veri boş dizi. */
export function parseOutbox(raw) {
  if (!raw) return [];
  try {
    const parsed = JSON.parse(raw);
    return Array.isArray(parsed) ? parsed.filter(isItem) : [];
  } catch {
    return [];
  }
}

export function readRaw(userId, tripId, storage = defaultStorage()) {
  if (!storage || userId == null || tripId == null) return null;
  try {
    return storage.getItem(outboxKey(userId, tripId));
  } catch {
    return null;
  }
}

export function readOutbox(userId, tripId, storage = defaultStorage()) {
  return parseOutbox(readRaw(userId, tripId, storage));
}

/** Kuyruğu yazar; boşsa anahtarı siler. true → yazıldı. */
export function writeOutbox(userId, tripId, items, storage = defaultStorage()) {
  if (!storage || userId == null || tripId == null) return false;
  try {
    if (!items.length) storage.removeItem(outboxKey(userId, tripId));
    else storage.setItem(outboxKey(userId, tripId), JSON.stringify(items));
    return true;
  } catch {
    return false; // kota/erişim hatası
  } finally {
    emitChange();
  }
}

/** Okur, fn ile dönüştürür, yazar (tek sekmede eşzamanlı; JS tek iş parçacıklı). Yeni diziyi döner. */
export function updateOutbox(userId, tripId, fn, storage = defaultStorage()) {
  const next = fn(readOutbox(userId, tripId, storage));
  writeOutbox(userId, tripId, next, storage);
  return next;
}

/** Bu kullanıcının kuyruğu olan sefer kimlikleri (başka kullanıcıların anahtarları hiç okunmaz). */
export function listOutboxTripIds(userId, storage = defaultStorage()) {
  if (!storage || userId == null) return [];
  const prefix = userPrefix(userId);
  const out = [];
  try {
    for (let i = 0; i < storage.length; i += 1) {
      const k = storage.key(i);
      if (k && k.startsWith(prefix)) {
        const id = Number(k.slice(prefix.length));
        if (Number.isFinite(id)) out.push(id);
      }
    }
  } catch {
    return out;
  }
  return out;
}

export const pendingItems = (items) => (items ?? []).filter((x) => x.state === "pending");
export const failedItems = (items) => (items ?? []).filter((x) => x.state === "failed");

/**
 * Öğeyi kuyruğun sonuna ekler.
 * Sonuç: { ok: true, item } | { ok: false, reason: "duplicate"|"full"|"storage" }
 *  - duplicate: aynı öğrenci + tür zaten bekliyor (çift dokunma).
 *  - full: OUTBOX_MAX dolu. Önce en eski "gönderilemedi" öğeleri atılır; yine doluysa yeni kayıt reddedilir
 *    (bekleyen bir yoklama kaydı asla sessizce silinmez).
 *  - storage: depoya yazılamadı (gizli mod/kota) — çağıran doğrudan göndermeyi deneyebilir.
 */
export function enqueueItem(userId, tripId, item, storage = defaultStorage(), max = OUTBOX_MAX) {
  if (!storage || userId == null) return { ok: false, reason: "storage" };
  let items = readOutbox(userId, tripId, storage);
  if (items.some((x) => x.state === "pending" && x.studentId === item.studentId && x.type === item.type)) {
    return { ok: false, reason: "duplicate" };
  }
  while (items.length >= max) {
    const idx = items.findIndex((x) => x.state === "failed");
    if (idx < 0) return { ok: false, reason: "full" };
    items = items.filter((_, i) => i !== idx);
  }
  const written = writeOutbox(userId, tripId, [...items, item], storage);
  if (!written) return { ok: false, reason: "storage" };
  // Yazım doğrulaması (bazı tarayıcılarda setItem sessizce başarısız olabilir).
  const ok = readOutbox(userId, tripId, storage).some((x) => x.clientEventId === item.clientEventId);
  return ok ? { ok: true, item } : { ok: false, reason: "storage" };
}

export function removeItem(userId, tripId, clientEventId, storage = defaultStorage()) {
  return updateOutbox(userId, tripId, (items) => items.filter((x) => x.clientEventId !== clientEventId), storage);
}

/** Kalıcı hata: öğe "gönderilemedi" listesine geçer (kuyrukta kalır ama gönderilmez, kullanıcı kaldırabilir). */
export function markFailed(userId, tripId, clientEventId, error, storage = defaultStorage()) {
  return updateOutbox(
    userId,
    tripId,
    (items) =>
      items.map((x) =>
        x.clientEventId === clientEventId
          ? { ...x, state: "failed", nextAttemptAt: null, error: { status: error?.status ?? null, message: error?.message || "Kayıt gönderilemedi." } }
          : x
      ),
    storage
  );
}

/** Geçici hata: deneme sayısı artar, sonraki deneme zamanı geri çekilmeyle ileri atılır. */
export function markRetry(userId, tripId, clientEventId, now = Date.now(), storage = defaultStorage()) {
  return updateOutbox(
    userId,
    tripId,
    (items) =>
      items.map((x) => {
        if (x.clientEventId !== clientEventId) return x;
        const attempts = (x.attempts ?? 0) + 1;
        return { ...x, attempts, nextAttemptAt: now + retryDelayMs(attempts) };
      }),
    storage
  );
}

/**
 * Saat kayması (400 "recordedAt gelecekte olamaz."): öğenin recordedAt'i yenisiyle değiştirilir, `restamped`
 * işaretlenir ve öğe hemen tekrar denenebilir (backoff sıfırlanır). Yalnız bir kez yapılır (çağıran kontrol eder).
 */
export function restampItem(userId, tripId, clientEventId, recordedAt, storage = defaultStorage()) {
  return updateOutbox(
    userId,
    tripId,
    (items) => items.map((x) => (x.clientEventId === clientEventId ? { ...x, recordedAt, restamped: true, nextAttemptAt: null } : x)),
    storage
  );
}

/** Kullanıcının tüm yoklama kuyruklarını siler (açık çıkış). Başka kullanıcıların anahtarlarına dokunmaz. */
export function clearUserOutboxes(userId, storage = defaultStorage()) {
  if (!storage || userId == null) return;
  const prefix = userPrefix(userId);
  const keys = [];
  try {
    for (let i = 0; i < storage.length; i += 1) {
      const k = storage.key(i);
      if (k && k.startsWith(prefix)) keys.push(k);
    }
  } catch {
    // o ana kadar bulunanlar silinir
  }
  for (const k of keys) {
    try {
      storage.removeItem(k);
    } catch {
      // yok say
    }
  }
  emitChange();
}

/** Kullanıcı "gönderilemedi" öğesini kaldırır (yalnız failed öğeler kaldırılabilir). */
export function dismissFailed(userId, tripId, clientEventId, storage = defaultStorage()) {
  return updateOutbox(
    userId,
    tripId,
    (items) => items.filter((x) => !(x.clientEventId === clientEventId && x.state === "failed")),
    storage
  );
}

// ---- gönderim kararları ----

/** Geri çekilme: 15 sn, 30 sn, 60 sn, 120 sn (üst sınır). attempts ≥ 1. */
export function retryDelayMs(attempts) {
  const n = Math.max(1, attempts | 0);
  return Math.min(MAX_RETRY_MS, BASE_RETRY_MS * 2 ** (n - 1));
}

/**
 * Hata sınıflandırması: "retry" (kuyrukta kalır) | "fail" (gönderilemedi listesine).
 *  - status 0/yok (fetch/ağ hatası), 5xx, 408, 429 → retry
 *  - 401 → retry (oturum düştü; aynı kullanıcı tekrar girince gönderilir, kayıt kaybolmaz)
 *  - 409 CONCURRENT_CONFLICT → retry (sunucu "tekrar dene" diyor)
 *  - diğer 4xx (400, 403, 404, 409 …) → fail
 */
export function classifyError(err, online = true) {
  if (!online) return "retry";
  const status = err?.status;
  if (status == null || status === 0 || !Number.isFinite(status)) return "retry";
  if (status >= 500) return "retry";
  if (status === 408 || status === 429 || status === 401) return "retry";
  if (status === 409 && err?.error === "CONCURRENT_CONFLICT") return "retry";
  if (status >= 400) return "fail";
  return "retry";
}

/** Sıradaki gönderilecek öğe: ilk pending öğe (FIFO). Zorlanmadıysa backoff süresi dolmamışsa null. */
export function nextDue(items, now = Date.now(), force = false) {
  const head = pendingItems(items)[0];
  if (!head) return null;
  if (!force && head.nextAttemptAt && head.nextAttemptAt > now) return null;
  return head;
}

/** POST gövdesi (API §10 + §30). */
export function requestBody(item) {
  const body = { studentId: item.studentId, clientEventId: item.clientEventId, recordedAt: item.recordedAt };
  if (item.type === "ABSENCE" && item.reason) body.reason = item.reason;
  return body;
}

// ---- ekran ----

/**
 * Roster satırlarına bekleyen kayıtları uygular (iyimser görünüm). Bekleyen öğeler sırayla işlenir; satıra
 * `status` (beklenen sonuç) ve `queued: { type, recordedAt, clientEventId }` eklenir. "Gönderilemedi" öğeler
 * uygulanmaz (sunucudaki gerçek durum görünür). Satır dizisi değişmez; yeni dizi döner.
 */
export function applyOutboxToRows(rows, items) {
  const pend = pendingItems(items);
  if (!pend.length || !rows?.length) return rows ?? [];
  const map = new Map(rows.map((r) => [r.studentId, r]));
  for (const it of pend) {
    const r = map.get(it.studentId);
    if (!r) continue;
    map.set(it.studentId, {
      ...r,
      status: STATUS_BY_TYPE[it.type] ?? r.status,
      queued: { type: it.type, recordedAt: it.recordedAt, clientEventId: it.clientEventId },
    });
  }
  return rows.map((r) => map.get(r.studentId) ?? r);
}

/** Sunucu kabul ettiğinde roster önbelleğine tek kaydı uygular (yeniden çekim gelene kadar titreme olmasın). */
export function applySentToRows(rows, item) {
  if (!Array.isArray(rows)) return rows;
  return rows.map((r) => (r.studentId === item.studentId ? { ...r, status: STATUS_BY_TYPE[item.type] ?? r.status } : r));
}
