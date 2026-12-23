/**
 * Sunucu saati tahmini (Sprint 13 F2). Telefon saati ileri/geri olabilir; backend `recordedAt` için
 * "en çok 2 dk ileri" kuralı uygular (400 "recordedAt gelecekte olamaz."). İstemci, BFF yanıtlarının `Date`
 * başlığından sunucu − istemci saat farkını (offset) hesaplar; kayıt zamanı damgalanırken `serverNow()` kullanılır.
 *
 * - Ölçüm: offset = (Date başlığı + 500 ms) − (istek başlangıcı + yanıt anı) / 2. `Date` saniye çözünürlüklüdür
 *   (aşağı yuvarlanır), +500 ms ortalama hatayı giderir. Gidiş-dönüş ≥ MAX_RTT_MS ise ölçüm güvenilmez → yok sayılır.
 * - Ölü bölge: |offset| < DEADBAND_MS ise 0 kabul edilir (ölçüm gürültüsü zaman damgalarını oynatmasın).
 * - Yalnız bellekte tutulur (her yanıtla güncellenir; telefon saati değişirse sonraki yanıtla düzelir).
 */

export const DEADBAND_MS = 2_000;
export const MAX_RTT_MS = 10_000;

let offsetMs = 0;
let measured = false;

/**
 * Bir yanıtın `Date` başlığını kaydeder.
 * @param {string|null|undefined} dateHeader HTTP `Date` başlığı (RFC 7231)
 * @param {number} sentAt istek başlangıcı (istemci ms)
 * @param {number} receivedAt yanıt anı (istemci ms)
 * @returns {boolean} ölçüm kabul edildi mi
 */
export function recordServerDate(dateHeader, sentAt, receivedAt) {
  if (!dateHeader) return false;
  const server = Date.parse(dateHeader);
  if (!Number.isFinite(server) || !Number.isFinite(sentAt) || !Number.isFinite(receivedAt)) return false;
  const rtt = receivedAt - sentAt;
  if (rtt < 0 || rtt >= MAX_RTT_MS) return false;
  const raw = server + 500 - (sentAt + receivedAt) / 2;
  offsetMs = Math.abs(raw) < DEADBAND_MS ? 0 : Math.round(raw);
  measured = true;
  return true;
}

/** Bilinen saat farkı (ms; sunucu − istemci). Ölçüm yoksa 0. */
export const clockOffsetMs = () => offsetMs;

/** En az bir ölçüm yapıldı mı? */
export const hasServerClock = () => measured;

/** Sunucu saatine göre şimdi (ms). */
export const serverNow = () => Date.now() + offsetMs;

/** İstemci saatiyle alınmış bir anı (ms) sunucu saatine çevirir; sonuç asla serverNow()'dan ileri olmaz. */
export function toServerTime(clientMs) {
  const now = serverNow();
  if (!Number.isFinite(clientMs)) return now;
  return Math.min(clientMs + offsetMs, now);
}

/**
 * Kuyrukta bekleyen bir ISO zaman damgasını yeniden damgalar: güncel farkla düzeltilmiş zaman, ama en çok
 * sunucuya göre "şimdi". Geçersiz metin → şimdi.
 */
export function restampIso(iso) {
  return new Date(toServerTime(Date.parse(iso))).toISOString();
}

/** Backend'in "recordedAt gelecekte olamaz." (400) hatası mı? (yoklama ve konum uçları aynı metni döner) */
export function isFutureRecordedAtError(err) {
  if (err?.status !== 400) return false;
  const texts = [err?.message, ...(Array.isArray(err?.fieldErrors) ? err.fieldErrors.map((f) => f?.message) : [])];
  return texts.some((t) => typeof t === "string" && /gelecekte olamaz/i.test(t));
}

/** Testler için: ölçümü sıfırlar. */
export function __resetServerClock() {
  offsetMs = 0;
  measured = false;
}
