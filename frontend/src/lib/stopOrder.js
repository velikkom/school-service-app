// Durakları konumlarına göre kısa bir yol sırasına dizer (zikzak rotayı önlemek için).
// İlk durak sabit kalır (yönetici başlangıcı seçer); en yakın komşu ile başlar, 2-opt ile kesişen
// kenarları düzeltir. Konumu olmayan duraklar mevcut sıralarıyla sona eklenir.

const R = 6371000;
const rad = (d) => (d * Math.PI) / 180;

export function distanceMeters(a, b) {
  const dLat = rad(b.latitude - a.latitude);
  const dLng = rad(b.longitude - a.longitude);
  const h = Math.sin(dLat / 2) ** 2 + Math.cos(rad(a.latitude)) * Math.cos(rad(b.latitude)) * Math.sin(dLng / 2) ** 2;
  return 2 * R * Math.asin(Math.sqrt(h));
}

const hasLocation = (s) => s.latitude != null && s.longitude != null;

export function pathLength(stops) {
  let total = 0;
  for (let i = 1; i < stops.length; i++) total += distanceMeters(stops[i - 1], stops[i]);
  return total;
}

/** stops: sıralı durak listesi ({ id, latitude, longitude }). Yeni sırayı döner (aynı nesneler). */
export function orderByProximity(stops) {
  const located = stops.filter(hasLocation);
  const unlocated = stops.filter((s) => !hasLocation(s));
  if (located.length < 3) return [...stops];

  // İlk konumlu durak başlangıç (listede başta değilse de onu esas alır).
  const start = located[0];
  const rest = located.slice(1);
  const path = [start];
  while (rest.length) {
    const last = path[path.length - 1];
    let best = 0;
    for (let i = 1; i < rest.length; i++) {
      if (distanceMeters(last, rest[i]) < distanceMeters(last, rest[best])) best = i;
    }
    path.push(rest.splice(best, 1)[0]);
  }

  // 2-opt (açık yol, başlangıç sabit): kenarları ters çevirerek toplam yolu kısalt.
  let improved = true;
  for (let guard = 0; improved && guard < 50; guard++) {
    improved = false;
    for (let i = 1; i < path.length - 1; i++) {
      for (let k = i + 1; k < path.length; k++) {
        const a = path[i - 1];
        const b = path[i];
        const c = path[k];
        const d = path[k + 1];
        const before = distanceMeters(a, b) + (d ? distanceMeters(c, d) : 0);
        const after = distanceMeters(a, c) + (d ? distanceMeters(b, d) : 0);
        if (after + 1e-6 < before) {
          const reversed = path.slice(i, k + 1).reverse();
          path.splice(i, reversed.length, ...reversed);
          improved = true;
        }
      }
    }
  }
  return [...path, ...unlocated];
}
