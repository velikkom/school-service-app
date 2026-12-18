import { describe, it, expect, beforeEach } from "vitest";
import {
  BAD_FIX_WINDOW_MS,
  BATCH_SIZE,
  MAX_ACCURACY_M,
  MAX_INTERVAL_MS,
  MIN_DISTANCE_M,
  MIN_INTERVAL_MS,
  QUEUE_MAX,
  chunk,
  clearQueue,
  enqueuePoint,
  forgetShare,
  haversineMeters,
  isAccurateFix,
  isNetworkFailure,
  isShareRemembered,
  pickBetterFix,
  queueKey,
  readQueue,
  rememberShare,
  removeFromQueue,
  shareKey,
  shouldSend,
  shouldSendFallback,
  trimQueue,
  writeQueue,
} from "@/features/trips/lib/locationThrottle";

// Meridyen boyunca 1 derece enlem ≈ 111 194.93 m (R = 6 371 000 m).
const M_PER_DEG_LAT = (6_371_000 * Math.PI) / 180;
const north = (p, meters) => ({ lat: p.lat + meters / M_PER_DEG_LAT, lng: p.lng });

/** Bellek içi Storage benzeri (getItem/setItem/removeItem). */
function memStorage(initial = {}) {
  const data = new Map(Object.entries(initial));
  return {
    data,
    getItem: (k) => (data.has(k) ? data.get(k) : null),
    setItem: (k, v) => data.set(k, String(v)),
    removeItem: (k) => data.delete(k),
  };
}

const pt = (i) => ({ lat: 38 + i / 1000, lng: 27, recordedAt: `2026-12-18T08:00:${String(i % 60).padStart(2, "0")}.${String(i).padStart(3, "0")}Z` });

describe("sabitler", () => {
  it("Sprint 5 kural değerleri", () => {
    expect(MIN_INTERVAL_MS).toBe(5000);
    expect(MAX_INTERVAL_MS).toBe(15000);
    expect(MIN_DISTANCE_M).toBe(30);
    expect(MAX_ACCURACY_M).toBe(100);
    expect(BAD_FIX_WINDOW_MS).toBe(60000);
    expect(QUEUE_MAX).toBe(500);
    expect(BATCH_SIZE).toBe(100);
    expect(queueKey(7)).toBe("ssp.locq.7");
    expect(shareKey(7)).toBe("ssp.locshare.7");
  });
});

describe("haversineMeters", () => {
  it("aynı nokta 0 m", () => {
    expect(haversineMeters({ lat: 38.4, lng: 27.1 }, { lat: 38.4, lng: 27.1 })).toBe(0);
  });
  it("meridyen boyunca mesafe ve simetri", () => {
    const a = { lat: 38.4, lng: 27.1 };
    const b = north(a, 1000);
    expect(haversineMeters(a, b)).toBeCloseTo(1000, 3);
    expect(haversineMeters(b, a)).toBeCloseTo(haversineMeters(a, b), 9);
  });
  it("bilinen uzun mesafe: İzmir–İstanbul ≈ 330 km", () => {
    const d = haversineMeters({ lat: 38.4237, lng: 27.1428 }, { lat: 41.0082, lng: 28.9784 });
    expect(d).toBeGreaterThan(320_000);
    expect(d).toBeLessThan(340_000);
  });
  it("antipodal noktada NaN üretmez", () => {
    expect(haversineMeters({ lat: 0, lng: 0 }, { lat: 0, lng: 180 })).toBeCloseTo(Math.PI * 6_371_000, 0);
  });
});

describe("isAccurateFix", () => {
  it("accuracy ≤ 100 kabul, > 100 red", () => {
    expect(isAccurateFix({ accuracy: 5 })).toBe(true);
    expect(isAccurateFix({ accuracy: 100 })).toBe(true);
    expect(isAccurateFix({ accuracy: 100.01 })).toBe(false);
    expect(isAccurateFix({ accuracy: 500 })).toBe(false);
  });
  it("accuracy bilinmiyorsa kabul", () => {
    expect(isAccurateFix({ accuracy: null })).toBe(true);
    expect(isAccurateFix({ accuracy: undefined })).toBe(true);
    expect(isAccurateFix({})).toBe(true);
    expect(isAccurateFix({ accuracy: NaN })).toBe(true);
    expect(isAccurateFix({ accuracy: Infinity })).toBe(true);
    expect(isAccurateFix(null)).toBe(true);
  });
});

describe("shouldSend", () => {
  const base = { lat: 38.4, lng: 27.1 };
  const prev = { ...base, at: 1_000_000 };

  it("önceki yoksa iyi konum gönderilir; kötü/boş konum gönderilmez", () => {
    expect(shouldSend(null, { ...base, accuracy: 10 }, 0)).toBe(true);
    expect(shouldSend(null, { ...base, accuracy: 101 }, 0)).toBe(false);
    expect(shouldSend(null, null, 0)).toBe(false);
    expect(shouldSend(prev, undefined, prev.at + 20_000)).toBe(false);
  });

  it("5 sn'den önce mesafe ne olursa olsun gönderilmez", () => {
    const far = { ...north(base, 5000), accuracy: 5 };
    expect(shouldSend(prev, far, prev.at)).toBe(false);
    expect(shouldSend(prev, far, prev.at + 4_999)).toBe(false);
  });

  it("tam 5 sn: ≥30 m ise gönderilir, <30 m ise gönderilmez", () => {
    expect(shouldSend(prev, { ...north(base, 30.5), accuracy: 5 }, prev.at + 5_000)).toBe(true);
    expect(shouldSend(prev, { ...north(base, 29.5), accuracy: 5 }, prev.at + 5_000)).toBe(false);
  });

  it("5–15 sn arasında durağan araç gönderilmez", () => {
    expect(shouldSend(prev, { ...base, accuracy: 5 }, prev.at + 14_999)).toBe(false);
  });

  it("tam 15 sn'de hareketsiz de olsa gönderilir", () => {
    expect(shouldSend(prev, { ...base, accuracy: 5 }, prev.at + 15_000)).toBe(true);
    expect(shouldSend(prev, { ...base, accuracy: null }, prev.at + 60_000)).toBe(true);
  });

  it("doğruluğu 100 m'yi aşan konum 15 sn sonra bile gönderilmez; tam 100 m gönderilir", () => {
    expect(shouldSend(prev, { ...base, accuracy: 100.5 }, prev.at + 30_000)).toBe(false);
    expect(shouldSend(prev, { ...base, accuracy: 100 }, prev.at + 15_000)).toBe(true);
  });
});

describe("shouldSendFallback / pickBetterFix", () => {
  it("60 sn dolmadan veya en iyi konum yokken yedek gönderilmez", () => {
    expect(shouldSendFallback(0, { accuracy: 300 }, 59_999)).toBe(false);
    expect(shouldSendFallback(0, null, 120_000)).toBe(false);
    expect(shouldSendFallback(0, undefined, 120_000)).toBe(false);
  });
  it("tam 60 sn ve sonrasında yedek gönderilir", () => {
    expect(shouldSendFallback(1000, { accuracy: 300 }, 61_000)).toBe(true);
    expect(shouldSendFallback(1000, { accuracy: 300 }, 90_000)).toBe(true);
  });
  it("en düşük accuracy kazanır; bilinmeyen accuracy en kötüsü sayılır", () => {
    const a = { lat: 1, lng: 1, accuracy: 300 };
    const b = { lat: 2, lng: 2, accuracy: 150 };
    const unknown = { lat: 3, lng: 3, accuracy: null };
    expect(pickBetterFix(null, a)).toBe(a);
    expect(pickBetterFix(a, b)).toBe(b);
    expect(pickBetterFix(b, a)).toBe(b);
    expect(pickBetterFix(a, unknown)).toBe(a);
    expect(pickBetterFix(unknown, a)).toBe(a);
    // eşitlikte mevcut korunur
    const a2 = { ...a, lat: 9 };
    expect(pickBetterFix(a, a2)).toBe(a);
  });
});

describe("isNetworkFailure", () => {
  it("çevrimdışı her zaman ağ hatası", () => {
    expect(isNetworkFailure({ status: 400 }, false)).toBe(true);
    expect(isNetworkFailure(null, false)).toBe(true);
  });
  it("status 0 / yok / 5xx ağ hatası", () => {
    expect(isNetworkFailure({ status: 0 })).toBe(true);
    expect(isNetworkFailure({})).toBe(true);
    expect(isNetworkFailure(new TypeError("Failed to fetch"))).toBe(true);
    expect(isNetworkFailure(undefined)).toBe(true);
    expect(isNetworkFailure({ status: 500 }, true)).toBe(true);
    expect(isNetworkFailure({ status: 502 })).toBe(true);
    expect(isNetworkFailure({ status: 503 })).toBe(true);
  });
  it("4xx ağ hatası değildir", () => {
    for (const status of [400, 401, 403, 404, 409, 422, 429, 499]) {
      expect(isNetworkFailure({ status }, true)).toBe(false);
    }
  });
});

describe("chunk", () => {
  it("varsayılan 100'lük parçalar", () => {
    const items = Array.from({ length: 250 }, (_, i) => i);
    const parts = chunk(items);
    expect(parts.map((p) => p.length)).toEqual([100, 100, 50]);
    expect(parts.flat()).toEqual(items);
  });
  it("tam katlar, boş dizi ve özel boyut", () => {
    expect(chunk(Array.from({ length: 200 }, (_, i) => i)).map((p) => p.length)).toEqual([100, 100]);
    expect(chunk([])).toEqual([]);
    expect(chunk([1, 2, 3, 4, 5], 2)).toEqual([[1, 2], [3, 4], [5]]);
    expect(chunk([1], 100)).toEqual([[1]]);
  });
});

describe("trimQueue", () => {
  it("sınırın altında/eşitinde aynen döner", () => {
    const a = [1, 2, 3];
    expect(trimQueue(a, 3)).toBe(a);
    expect(trimQueue(a)).toBe(a);
  });
  it("sınırı aşınca en eskiler atılır", () => {
    expect(trimQueue([1, 2, 3, 4, 5], 3)).toEqual([3, 4, 5]);
    const big = Array.from({ length: QUEUE_MAX + 7 }, (_, i) => i);
    const out = trimQueue(big);
    expect(out).toHaveLength(QUEUE_MAX);
    expect(out[0]).toBe(7);
    expect(out[out.length - 1]).toBe(QUEUE_MAX + 6);
  });
});

describe("kuyruk (localStorage)", () => {
  let s;
  beforeEach(() => {
    s = memStorage();
  });

  it("boş/eksik anahtar → []", () => {
    expect(readQueue(7, s)).toEqual([]);
  });

  it("bozuk JSON ve dizi olmayan değer → []", () => {
    s.setItem(queueKey(7), "{not json");
    expect(readQueue(7, s)).toEqual([]);
    s.setItem(queueKey(7), JSON.stringify({ lat: 1 }));
    expect(readQueue(7, s)).toEqual([]);
    s.setItem(queueKey(7), "null");
    expect(readQueue(7, s)).toEqual([]);
  });

  it("geçersiz noktalar süzülür", () => {
    s.setItem(
      queueKey(7),
      JSON.stringify([pt(1), { lat: "38", lng: 27, recordedAt: "x" }, { lat: 1, lng: 2 }, null, { lat: 1, lng: 2, recordedAt: 5 }, pt(2)])
    );
    expect(readQueue(7, s)).toEqual([pt(1), pt(2)]);
  });

  it("storage yoksa okuma [] ve yazma sessiz", () => {
    expect(readQueue(7, null)).toEqual([]);
    expect(() => writeQueue(7, [pt(1)], null)).not.toThrow();
  });

  it("getItem fırlatırsa [] döner; setItem fırlatırsa yazma sessizce geçer", () => {
    const bad = { getItem: () => { throw new Error("denied"); }, setItem: () => { throw new Error("quota"); }, removeItem: () => { throw new Error("x"); } };
    expect(readQueue(7, bad)).toEqual([]);
    expect(() => writeQueue(7, [pt(1)], bad)).not.toThrow();
    expect(() => clearQueue(7, bad)).not.toThrow();
  });

  it("enqueuePoint ekler ve uzunluğu döner; seferler ayrı tutulur", () => {
    expect(enqueuePoint(7, pt(1), s)).toBe(1);
    expect(enqueuePoint(7, pt(2), s)).toBe(2);
    expect(enqueuePoint(8, pt(3), s)).toBe(1);
    expect(readQueue(7, s)).toEqual([pt(1), pt(2)]);
    expect(readQueue(8, s)).toEqual([pt(3)]);
  });

  it("kuyruk 500 ile sınırlı: taşınca en eski düşer", () => {
    const full = Array.from({ length: QUEUE_MAX }, (_, i) => pt(i));
    writeQueue(7, full, s);
    expect(readQueue(7, s)).toHaveLength(QUEUE_MAX);
    expect(enqueuePoint(7, pt(QUEUE_MAX), s)).toBe(QUEUE_MAX);
    const q = readQueue(7, s);
    expect(q).toHaveLength(QUEUE_MAX);
    expect(q[0]).toEqual(pt(1));
    expect(q[q.length - 1]).toEqual(pt(QUEUE_MAX));
  });

  it("writeQueue 500'den fazlasını kırparak yazar; boş dizi anahtarı siler", () => {
    writeQueue(7, Array.from({ length: QUEUE_MAX + 20 }, (_, i) => pt(i)), s);
    const q = readQueue(7, s);
    expect(q).toHaveLength(QUEUE_MAX);
    expect(q[0]).toEqual(pt(20));
    writeQueue(7, [], s);
    expect(s.getItem(queueKey(7))).toBeNull();
  });

  it("removeFromQueue recordedAt+lat+lng eşleşmesiyle siler", () => {
    writeQueue(7, [pt(1), pt(2), pt(3)], s);
    // aynı recordedAt, farklı koordinat → silinmez
    expect(removeFromQueue(7, [{ ...pt(2), lng: 99 }], s)).toBe(3);
    // nesne kimliği değil değer eşleşmesi
    expect(removeFromQueue(7, [JSON.parse(JSON.stringify(pt(2)))], s)).toBe(2);
    expect(readQueue(7, s)).toEqual([pt(1), pt(3)]);
    expect(removeFromQueue(7, [pt(1), pt(3), pt(9)], s)).toBe(0);
    expect(s.getItem(queueKey(7))).toBeNull();
  });

  it("removeFromQueue boş liste ile kuyruğu değiştirmez", () => {
    writeQueue(7, [pt(1)], s);
    expect(removeFromQueue(7, [], s)).toBe(1);
  });

  it("clearQueue anahtarı siler", () => {
    writeQueue(7, [pt(1)], s);
    clearQueue(7, s);
    expect(s.getItem(queueKey(7))).toBeNull();
    expect(readQueue(7, s)).toEqual([]);
  });

  it("varsayılan storage window.localStorage", () => {
    window.localStorage.clear();
    enqueuePoint(42, pt(1));
    expect(JSON.parse(window.localStorage.getItem("ssp.locq.42"))).toEqual([pt(1)]);
    clearQueue(42);
    expect(window.localStorage.getItem("ssp.locq.42")).toBeNull();
  });
});

describe("hatırlanan paylaşım", () => {
  it("remember / isRemembered / forget", () => {
    const s = memStorage();
    expect(isShareRemembered(7, s)).toBe(false);
    rememberShare(7, s);
    expect(s.getItem("ssp.locshare.7")).toBe("1");
    expect(isShareRemembered(7, s)).toBe(true);
    expect(isShareRemembered(8, s)).toBe(false);
    forgetShare(7, s);
    expect(isShareRemembered(7, s)).toBe(false);
  });
  it("yalnız '1' değeri hatırlanmış sayılır", () => {
    const s = memStorage({ "ssp.locshare.7": "true" });
    expect(isShareRemembered(7, s)).toBe(false);
  });
  it("storage yok veya fırlatıyorsa hata vermez", () => {
    const bad = { getItem: () => { throw new Error("x"); }, setItem: () => { throw new Error("x"); }, removeItem: () => { throw new Error("x"); } };
    expect(isShareRemembered(7, bad)).toBe(false);
    expect(() => rememberShare(7, bad)).not.toThrow();
    expect(() => forgetShare(7, bad)).not.toThrow();
    expect(isShareRemembered(7, null)).toBe(false);
    expect(() => rememberShare(7, null)).not.toThrow();
    expect(() => forgetShare(7, null)).not.toThrow();
  });
  it("varsayılan storage window.localStorage", () => {
    window.localStorage.clear();
    rememberShare(42);
    expect(window.localStorage.getItem("ssp.locshare.42")).toBe("1");
    expect(isShareRemembered(42)).toBe(true);
    forgetShare(42);
    expect(window.localStorage.getItem("ssp.locshare.42")).toBeNull();
  });
});
