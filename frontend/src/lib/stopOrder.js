// Durakları konumlarına göre kısa bir yol sırasına dizer (zikzak rotayı önlemek için).
// Okul verilmezse ilk durak sabit kalır (yönetici başlangıcı seçer); okul verilirse yol okula bağlanır (V23); en yakın komşu ile başlar, 2-opt ile kesişen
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

/**
 * stops: sıralı durak listesi ({ id, latitude, longitude }). Yeni sırayı döner (aynı nesneler).
 *
 * options.school ({ latitude, longitude }) ve options.direction (V23): okulun konumu varsa yol okula bağlanır —
 *  - AFTERNOON (Dağıtım): yol okuldan başlar; okuldan en yakın komşu, ardından okul sabit başlangıç olarak 2-opt.
 *  - MORNING (Toplama): yol aynı şekilde okuldan dışarı doğru kurulur ve ters çevrilir; böylece okulda biter.
 * Okul (veya konumu) yoksa eski davranış: ilk konumlu durak sabit başlangıçtır. Okul sonuç listesinde yer almaz.
 */
export function orderByProximity(stops, { school = null, direction } = {}) {
  const located = stops.filter(hasLocation);
  const unlocated = stops.filter((s) => !hasLocation(s));
  const anchored = school != null && hasLocation(school);

  if (anchored) {
    // Okul sabit başlangıçken 2 durak bile sıralanabilir.
    if (located.length < 2) return [...stops];
    const path = improve(nearestNeighbour(school, located));
    const ordered = path.slice(1); // okulu çıkar
    if (direction !== "AFTERNOON") ordered.reverse(); // Toplama: okula doğru biter
    return [...ordered, ...unlocated];
  }

  if (located.length < 3) return [...stops];
  // İlk konumlu durak başlangıç (listede başta değilse de onu esas alır).
  const path = improve(nearestNeighbour(located[0], located.slice(1)));
  return [...path, ...unlocated];
}

/** start'tan başlayıp her adımda en yakın durağa giden yol ([start, ...rest]). */
function nearestNeighbour(start, candidates) {
  const rest = [...candidates];
  const path = [start];
  while (rest.length) {
    const last = path[path.length - 1];
    let best = 0;
    for (let i = 1; i < rest.length; i++) {
      if (distanceMeters(last, rest[i]) < distanceMeters(last, rest[best])) best = i;
    }
    path.push(rest.splice(best, 1)[0]);
  }
  return path;
}

/** 2-opt (açık yol, başlangıç sabit): kenarları ters çevirerek toplam yolu kısaltır (yerinde). */
function improve(path) {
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
  return path;
}
