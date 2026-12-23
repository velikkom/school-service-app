/**
 * Açık çıkışta (Sprint 13 F1) bu cihazdaki kullanıcıya ait bekleyen saha verisini temizler:
 *  - yoklama kuyrukları `ssp.attq.<userId>.*`
 *  - konum kuyrukları `ssp.locq.<userId>.*`
 *  - kullanıcıya bağlı olmayan eski konum kuyrukları `ssp.locq.<tripId>` (sahibi bilinmez; gönderilmez)
 *  - hatırlanan konum paylaşımları `ssp.locshare.*` (sonraki kullanıcıda paylaşım kendiliğinden başlamasın)
 * Başka kullanıcıların kuyruklarına dokunmaz. Hata fırlatmaz.
 */

import { clearUserOutboxes, defaultStorage, listOutboxTripIds, pendingItems, readOutbox } from "./attendanceOutbox";
import { clearUserQueues, forgetAllShares, purgeLegacyQueues, queueUserPrefix, readQueue } from "./locationThrottle";

/**
 * Kullanıcının bu cihazda gönderilmeyi bekleyen saha kayıtları: { attendance, locations }.
 * attendance: bekleyen (pending) yoklama öğeleri ("gönderilemedi" olanlar sayılmaz); locations: konum noktaları.
 * Hata fırlatmaz.
 */
export function countUserPendingFieldItems(userId, storage = defaultStorage()) {
  const out = { attendance: 0, locations: 0 };
  if (!storage || userId == null) return out;
  try {
    for (const tripId of listOutboxTripIds(userId, storage)) {
      out.attendance += pendingItems(readOutbox(userId, tripId, storage)).length;
    }
    const prefix = queueUserPrefix(userId);
    const tripIds = [];
    for (let i = 0; i < storage.length; i += 1) {
      const k = storage.key(i);
      if (k && k.startsWith(prefix)) tripIds.push(k.slice(prefix.length));
    }
    for (const tripId of tripIds) out.locations += readQueue(userId, tripId, storage).length;
  } catch {
    // o ana kadar sayılanlar
  }
  return out;
}

/** Çıkış onayı metni; bekleyen kayıt yoksa null. */
export function pendingLogoutWarning({ attendance, locations }) {
  if (!attendance && !locations) return null;
  const what = attendance ? `${attendance} yoklama kaydı` : `${locations} konum kaydı`;
  return {
    title: "Gönderilmemiş kayıtlar var",
    message: `Bu telefonda henüz gönderilmemiş ${what} var. Çıkış yaparsanız bu kayıtlar silinir. Önce bağlantıyı bekleyip 'Şimdi gönder' ile göndermeniz önerilir.`,
    acceptLabel: "Yine de çıkış yap",
    rejectLabel: "Vazgeç",
    tone: "danger",
  };
}

export function clearUserFieldQueues(userId, storage = defaultStorage()) {
  if (!storage) return;
  try {
    if (userId != null) {
      clearUserOutboxes(userId, storage);
      clearUserQueues(userId, storage);
    }
    purgeLegacyQueues(storage);
    forgetAllShares(storage);
  } catch {
    // çıkış akışı engellenmez
  }
}
