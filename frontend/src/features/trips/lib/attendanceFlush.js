/**
 * Bağlantısız yoklama kuyruğunun gönderimi (Sprint 10, API §30). React'e bağlı değildir.
 *
 * Kurallar:
 *  - Öğeler TEK TEK ve sırayla (FIFO) gönderilir: biniş, aynı öğrencinin inişinden önce gider.
 *  - 200/201 → öğe silinir (onSent çağrılır).
 *  - Geçici hata (ağ, 5xx, 408, 429, 401) → öğe kalır, backoff ile ileri atılır ve tur BİTER (sıradakiler
 *    bu öğenin arkasında bekler; sıra bozulmaz).
 *  - Kalıcı hata (diğer 4xx) → öğe "gönderilemedi" olur (onFailed) ve tur bir SONRAKİ öğeyle sürer
 *    (kalıcı hatalı öğe kuyruğu tıkamaz).
 *  - Saat kayması (400 "recordedAt gelecekte olamaz.", Sprint 13 F2) → öğe güncel sunucu saatine göre BİR KEZ
 *    yeniden damgalanır ve hemen tekrar denenir; ikinci kez aynı hata gelirse diğer 4xx gibi "gönderilemedi".
 *  - Aynı kullanıcı+sefer kuyruğu için aynı anda tek tur çalışır (bellekteki in-flight haritası).
 */

import { isFutureRecordedAtError, restampIso } from "@/lib/time/serverClock";
import {
  classifyError,
  markFailed,
  markRetry,
  nextDue,
  readOutbox,
  removeItem,
  restampItem,
  defaultStorage,
  OUTBOX_MAX,
} from "./attendanceOutbox";

const inflight = new Map(); // outbox anahtarı → Promise

const isOnlineDefault = () => typeof navigator === "undefined" || navigator.onLine !== false;

/**
 * Kuyruğu boşaltmayı dener.
 * @param {object} o
 * @param {number|string} o.userId  oturumdaki kullanıcı (anahtarın parçası)
 * @param {number|string} o.tripId
 * @param {(item) => Promise<unknown>} o.send  öğeyi POST eder; hata ApiError ({ status, message }) fırlatır
 * @param {boolean} [o.force]  backoff süresini yok say (online/görünür olunca, "Seferi tamamla", "Tekrar dene")
 * @param {(item, response) => void} [o.onSent]
 * @param {(item, err) => void} [o.onFailed]
 * @param {Storage} [o.storage]
 * @param {() => number} [o.now]
 * @param {() => boolean} [o.isOnline]
 * @param {(iso: string) => string} [o.restamp]  saat kayması düzeltmesi (varsayılan: serverClock.restampIso)
 * @returns {Promise<{ sent: object[], failed: object[], stoppedBy: object|null }>}
 */
export async function flushOutbox(o) {
  const key = `${o.userId}.${o.tripId}`;
  const running = inflight.get(key);
  if (running) {
    const res = await running;
    if (!o.force) return res;
    // Zorlanan istek: çalışan tur bittikten sonra bir tur daha (ör. "Seferi tamamla" son durumu görmek ister).
    if (inflight.get(key)) return inflight.get(key);
  }
  const p = runFlush(o).finally(() => inflight.delete(key));
  inflight.set(key, p);
  return p;
}

async function runFlush({
  userId,
  tripId,
  send,
  force = false,
  onSent,
  onFailed,
  storage = defaultStorage(),
  now = Date.now,
  isOnline = isOnlineDefault,
  restamp = restampIso,
}) {
  const result = { sent: [], failed: [], stoppedBy: null };
  if (userId == null || tripId == null || !storage) return result;
  if (!isOnline()) return result;
  const restampedNow = new Set();
  // Her öğe en çok bir kez denenir (+ saat kayması için bir yeniden deneme); döngü buna göre sınırlıdır.
  for (let i = 0; i < 2 * OUTBOX_MAX + 1; i += 1) {
    const item = nextDue(readOutbox(userId, tripId, storage), now(), force);
    if (!item) break;
    try {
      const response = await send(item);
      removeItem(userId, tripId, item.clientEventId, storage);
      result.sent.push(item);
      onSent?.(item, response);
    } catch (err) {
      if (!item.restamped && !restampedNow.has(item.clientEventId) && isFutureRecordedAtError(err)) {
        restampedNow.add(item.clientEventId); // depo yazılamasa bile bu turda bir kez
        restampItem(userId, tripId, item.clientEventId, restamp(item.recordedAt), storage);
        continue;
      }
      if (classifyError(err, isOnline()) === "retry") {
        markRetry(userId, tripId, item.clientEventId, now(), storage);
        result.stoppedBy = item;
        break;
      }
      markFailed(userId, tripId, item.clientEventId, err, storage);
      result.failed.push({ ...item, error: { status: err?.status ?? null, message: err?.message } });
      onFailed?.(item, err);
    }
  }
  return result;
}

/** Testler için: bellekteki in-flight durumunu temizler. */
export function __resetFlushState() {
  inflight.clear();
}
