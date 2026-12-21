import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import {
  OUTBOX_MAX,
  applyOutboxToRows,
  applySentToRows,
  classifyError,
  createItem,
  dismissFailed,
  emitChange,
  enqueueItem,
  failedItems,
  listOutboxTripIds,
  markFailed,
  markRetry,
  newClientEventId,
  nextDue,
  outboxKey,
  parseOutbox,
  pendingItems,
  readOutbox,
  removeItem,
  requestBody,
  retryDelayMs,
  subscribeOutbox,
  writeOutbox,
} from "@/features/trips/lib/attendanceOutbox";

const UUID_V4 = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/;
const NOW = Date.parse("2026-12-21T06:30:00.000Z");

let seq = 0;
/** Deterministik öğe (clientEventId sırayla). */
function item(extra = {}) {
  seq += 1;
  return {
    clientEventId: `00000000-0000-4000-8000-${String(seq).padStart(12, "0")}`,
    type: "BOARDING",
    tripId: 7,
    studentId: 1,
    recordedAt: "2026-12-21T06:30:00.000Z",
    state: "pending",
    attempts: 0,
    nextAttemptAt: null,
    ...extra,
  };
}

/** Hata atan / sessizce yazmayan sahte depo. */
function brokenStorage({ throwOnSet = false, silent = false } = {}) {
  const map = new Map();
  return {
    get length() {
      return map.size;
    },
    key: (i) => [...map.keys()][i] ?? null,
    getItem: (k) => (map.has(k) ? map.get(k) : null),
    setItem: (k, v) => {
      if (throwOnSet) throw new Error("QuotaExceededError");
      if (!silent) map.set(k, String(v));
    },
    removeItem: (k) => map.delete(k),
  };
}

beforeEach(() => {
  localStorage.clear();
  seq = 0;
});
afterEach(() => vi.restoreAllMocks());

describe("anahtar ve kimlik", () => {
  it("depolama anahtarı ssp.attq.<userId>.<tripId>", () => {
    expect(outboxKey(5, 7)).toBe("ssp.attq.5.7");
  });

  it("crypto.randomUUID varsa onu kullanır", () => {
    const cryptoObj = { randomUUID: () => "11111111-2222-4333-8444-555555555555" };
    expect(newClientEventId(cryptoObj)).toBe("11111111-2222-4333-8444-555555555555");
  });

  it("randomUUID hata verirse / yoksa getRandomValues ile v4 UUID üretir", () => {
    const cryptoObj = {
      randomUUID: () => {
        throw new Error("insecure context");
      },
      getRandomValues: (bytes) => bytes.fill(0xff),
    };
    const id = newClientEventId(cryptoObj);
    expect(id).toMatch(UUID_V4);
    expect(id).toBe("ffffffff-ffff-4fff-bfff-ffffffffffff");
  });

  it("crypto hiç yoksa Math.random ile yine geçerli v4 UUID", () => {
    vi.spyOn(Math, "random").mockReturnValue(0);
    const id = newClientEventId(null);
    expect(id).toBe("00000000-0000-4000-8000-000000000000");
    expect(id).toMatch(UUID_V4);
  });

  it("varsayılan (jsdom crypto) her çağrıda farklı geçerli UUID", () => {
    const ids = new Set(Array.from({ length: 50 }, () => newClientEventId()));
    expect(ids.size).toBe(50);
    for (const id of ids) expect(id).toMatch(UUID_V4);
  });
});

describe("createItem / requestBody", () => {
  it("öğe alanları: dokunma anı, pending, sayısal id'ler", () => {
    const it1 = createItem({ type: "BOARDING", tripId: "7", studentId: "3", studentName: "Can" }, { now: NOW });
    expect(it1).toMatchObject({
      type: "BOARDING",
      tripId: 7,
      studentId: 3,
      studentName: "Can",
      recordedAt: "2026-12-21T06:30:00.000Z",
      state: "pending",
      attempts: 0,
      nextAttemptAt: null,
    });
    expect(it1.clientEventId).toMatch(UUID_V4);
    expect(it1).not.toHaveProperty("reason");
  });

  it("reason yalnız ABSENCE'ta saklanır", () => {
    expect(createItem({ type: "ABSENCE", tripId: 7, studentId: 3, reason: "Hasta" }, { now: NOW }).reason).toBe("Hasta");
    expect(createItem({ type: "BOARDING", tripId: 7, studentId: 3, reason: "x" }, { now: NOW })).not.toHaveProperty("reason");
    expect(createItem({ type: "ABSENCE", tripId: 7, studentId: 3, reason: "" }, { now: NOW })).not.toHaveProperty("reason");
  });

  it("POST gövdesi API §30: studentId, clientEventId, recordedAt (+ reason yalnız devamsızlıkta)", () => {
    const b = item({ studentName: "Can", attempts: 3, state: "pending" });
    expect(requestBody(b)).toEqual({ studentId: 1, clientEventId: b.clientEventId, recordedAt: b.recordedAt });
    const a = item({ type: "ABSENCE", reason: "Hasta" });
    expect(requestBody(a)).toEqual({ studentId: 1, clientEventId: a.clientEventId, recordedAt: a.recordedAt, reason: "Hasta" });
    expect(requestBody(item({ type: "DROPOFF", reason: "x" }))).not.toHaveProperty("reason");
  });
});

describe("okuma / yazma", () => {
  it("bozuk JSON ve geçersiz öğeler atılır", () => {
    expect(parseOutbox(null)).toEqual([]);
    expect(parseOutbox("{bozuk")).toEqual([]);
    expect(parseOutbox(JSON.stringify({ a: 1 }))).toEqual([]);
    const good = item();
    const raw = JSON.stringify([good, { ...good, type: "OTHER" }, { ...good, state: "sent" }, { ...good, studentId: "x" }, null]);
    expect(parseOutbox(raw)).toEqual([good]);
  });

  it("boş dizi yazmak anahtarı siler", () => {
    writeOutbox(1, 7, [item()]);
    expect(localStorage.getItem("ssp.attq.1.7")).not.toBeNull();
    writeOutbox(1, 7, []);
    expect(localStorage.getItem("ssp.attq.1.7")).toBeNull();
  });

  it("userId/tripId yoksa ya da depo yoksa yazmaz", () => {
    expect(writeOutbox(null, 7, [item()])).toBe(false);
    expect(writeOutbox(1, null, [item()])).toBe(false);
    expect(writeOutbox(1, 7, [item()], null)).toBe(false);
    expect(readOutbox(null, 7)).toEqual([]);
  });

  it("listOutboxTripIds yalnız bu kullanıcının anahtarlarını döner (önek çakışması yok)", () => {
    writeOutbox(1, 7, [item()]);
    writeOutbox(1, 9, [item()]);
    writeOutbox(11, 8, [item()]); // "ssp.attq.11." "ssp.attq.1." ile başlamaz
    writeOutbox(2, 10, [item()]);
    localStorage.setItem("ssp.locq.7", "[]");
    localStorage.setItem("ssp.attq.1.abc", "[]");
    expect(listOutboxTripIds(1).sort()).toEqual([7, 9]);
    expect(listOutboxTripIds(11)).toEqual([8]);
    expect(listOutboxTripIds(null)).toEqual([]);
  });
});

describe("enqueueItem", () => {
  it("kuyruğun sonuna ekler (FIFO)", () => {
    const a = item({ studentId: 1 });
    const b = item({ studentId: 2 });
    expect(enqueueItem(1, 7, a)).toEqual({ ok: true, item: a });
    expect(enqueueItem(1, 7, b).ok).toBe(true);
    expect(readOutbox(1, 7).map((x) => x.studentId)).toEqual([1, 2]);
  });

  it("aynı öğrenci + tür zaten bekliyorsa tekrar eklenmez (çift dokunma)", () => {
    enqueueItem(1, 7, item({ studentId: 1, type: "BOARDING" }));
    expect(enqueueItem(1, 7, item({ studentId: 1, type: "BOARDING" }))).toEqual({ ok: false, reason: "duplicate" });
    // Başka tür ya da başka öğrenci serbest.
    expect(enqueueItem(1, 7, item({ studentId: 1, type: "DROPOFF" })).ok).toBe(true);
    expect(enqueueItem(1, 7, item({ studentId: 2, type: "BOARDING" })).ok).toBe(true);
    expect(readOutbox(1, 7)).toHaveLength(3);
  });

  it("aynı öğrenci + tür 'gönderilemedi' durumundaysa yeni kayıt eklenebilir", () => {
    enqueueItem(1, 7, item({ studentId: 1, state: "failed" }));
    expect(enqueueItem(1, 7, item({ studentId: 1 })).ok).toBe(true);
  });

  it("kullanıcı/sefer bazında ayrı kuyruk", () => {
    enqueueItem(1, 7, item({ studentId: 1 }));
    expect(enqueueItem(2, 7, item({ studentId: 1 })).ok).toBe(true);
    expect(enqueueItem(1, 8, item({ studentId: 1 })).ok).toBe(true);
    expect(readOutbox(1, 7)).toHaveLength(1);
    expect(readOutbox(2, 7)).toHaveLength(1);
  });

  it("varsayılan üst sınır 200", () => {
    expect(OUTBOX_MAX).toBe(200);
    const many = Array.from({ length: 200 }, (_, i) => item({ studentId: i + 1 }));
    writeOutbox(1, 7, many);
    expect(enqueueItem(1, 7, item({ studentId: 999 }))).toEqual({ ok: false, reason: "full" });
    expect(readOutbox(1, 7)).toHaveLength(200);
  });

  it("dolu kuyrukta önce en eski 'gönderilemedi' öğe atılır, bekleyen asla atılmaz", () => {
    const p1 = item({ studentId: 1 });
    const f1 = item({ studentId: 2, state: "failed" });
    const p2 = item({ studentId: 3 });
    const f2 = item({ studentId: 4, state: "failed" });
    writeOutbox(1, 7, [p1, f1, p2, f2]);
    const n1 = item({ studentId: 5 });
    expect(enqueueItem(1, 7, n1, localStorage, 4).ok).toBe(true);
    expect(readOutbox(1, 7).map((x) => x.clientEventId)).toEqual([p1, p2, f2, n1].map((x) => x.clientEventId));
    const n2 = item({ studentId: 6 });
    expect(enqueueItem(1, 7, n2, localStorage, 4).ok).toBe(true);
    expect(readOutbox(1, 7).map((x) => x.clientEventId)).toEqual([p1, p2, n1, n2].map((x) => x.clientEventId));
    // Artık hepsi bekleyen: yeni kayıt reddedilir, mevcutlar korunur.
    expect(enqueueItem(1, 7, item({ studentId: 7 }), localStorage, 4)).toEqual({ ok: false, reason: "full" });
    expect(readOutbox(1, 7)).toHaveLength(4);
  });

  it("depo yoksa / yazım hata verirse / sessizce yazmazsa reason=storage", () => {
    expect(enqueueItem(1, 7, item(), null)).toEqual({ ok: false, reason: "storage" });
    expect(enqueueItem(null, 7, item())).toEqual({ ok: false, reason: "storage" });
    expect(enqueueItem(1, 7, item(), brokenStorage({ throwOnSet: true }))).toEqual({ ok: false, reason: "storage" });
    expect(enqueueItem(1, 7, item(), brokenStorage({ silent: true }))).toEqual({ ok: false, reason: "storage" });
  });
});

describe("öğe durumları", () => {
  it("removeItem yalnız o kimliği siler", () => {
    const a = item({ studentId: 1 });
    const b = item({ studentId: 2 });
    writeOutbox(1, 7, [a, b]);
    expect(removeItem(1, 7, a.clientEventId)).toEqual([b]);
    expect(readOutbox(1, 7)).toEqual([b]);
  });

  it("markFailed gerekçeyi saklar; mesaj yoksa varsayılan", () => {
    const a = item({ nextAttemptAt: NOW + 1000, attempts: 2 });
    const b = item({ studentId: 2 });
    writeOutbox(1, 7, [a, b]);
    markFailed(1, 7, a.clientEventId, { status: 400, message: "recordedAt gelecekte olamaz." });
    const [fa, fb] = readOutbox(1, 7);
    expect(fa).toMatchObject({ state: "failed", nextAttemptAt: null, error: { status: 400, message: "recordedAt gelecekte olamaz." } });
    expect(fb).toEqual(b);
    markFailed(1, 7, b.clientEventId, undefined);
    expect(readOutbox(1, 7)[1].error).toEqual({ status: null, message: "Kayıt gönderilemedi." });
  });

  it("markRetry deneme sayısını artırır ve backoff uygular (15/30/60/120 sn)", () => {
    const a = item();
    writeOutbox(1, 7, [a]);
    const expected = [15_000, 30_000, 60_000, 120_000, 120_000];
    expected.forEach((delay, i) => {
      markRetry(1, 7, a.clientEventId, NOW);
      const [x] = readOutbox(1, 7);
      expect(x.attempts).toBe(i + 1);
      expect(x.nextAttemptAt).toBe(NOW + delay);
      expect(x.state).toBe("pending");
    });
  });

  it("retryDelayMs: 0/negatif 1 sayılır, üst sınır 120 sn", () => {
    expect(retryDelayMs(0)).toBe(15_000);
    expect(retryDelayMs(-3)).toBe(15_000);
    expect(retryDelayMs(1)).toBe(15_000);
    expect(retryDelayMs(2)).toBe(30_000);
    expect(retryDelayMs(3)).toBe(60_000);
    expect(retryDelayMs(4)).toBe(120_000);
    expect(retryDelayMs(10)).toBe(120_000);
  });

  it("dismissFailed yalnız 'gönderilemedi' öğeyi kaldırır", () => {
    const p = item({ studentId: 1 });
    const f = item({ studentId: 2, state: "failed" });
    writeOutbox(1, 7, [p, f]);
    dismissFailed(1, 7, p.clientEventId);
    expect(readOutbox(1, 7)).toHaveLength(2);
    dismissFailed(1, 7, f.clientEventId);
    expect(readOutbox(1, 7)).toEqual([p]);
  });

  it("pendingItems / failedItems", () => {
    const p = item();
    const f = item({ state: "failed" });
    expect(pendingItems([p, f])).toEqual([p]);
    expect(failedItems([p, f])).toEqual([f]);
    expect(pendingItems(undefined)).toEqual([]);
  });
});

describe("classifyError", () => {
  it.each([
    [{ status: 0 }, "retry"],
    [{}, "retry"],
    [undefined, "retry"],
    [new TypeError("Failed to fetch"), "retry"],
    [{ status: 500 }, "retry"],
    [{ status: 502 }, "retry"],
    [{ status: 503 }, "retry"],
    [{ status: 408 }, "retry"],
    [{ status: 429 }, "retry"],
    [{ status: 401 }, "retry"],
    [{ status: 409, error: "CONCURRENT_CONFLICT" }, "retry"],
    [{ status: 409, error: "CONFLICT" }, "fail"],
    [{ status: 400 }, "fail"],
    [{ status: 403 }, "fail"],
    [{ status: 404 }, "fail"],
    [{ status: 422 }, "fail"],
  ])("%j → %s", (err, expected) => {
    expect(classifyError(err)).toBe(expected);
  });

  it("çevrimdışıyken her hata geçici sayılır", () => {
    expect(classifyError({ status: 400 }, false)).toBe("retry");
  });
});

describe("nextDue", () => {
  it("ilk bekleyen öğe (gönderilemedi atlanır)", () => {
    const f = item({ state: "failed" });
    const p1 = item({ studentId: 2 });
    const p2 = item({ studentId: 3 });
    expect(nextDue([f, p1, p2], NOW)).toBe(p1);
    expect(nextDue([f], NOW)).toBeNull();
    expect(nextDue([], NOW)).toBeNull();
  });

  it("backoff süresi dolmadıysa null; force ya da süre dolunca öğe", () => {
    const p = item({ nextAttemptAt: NOW + 15_000 });
    expect(nextDue([p], NOW)).toBeNull();
    expect(nextDue([p], NOW, true)).toBe(p);
    expect(nextDue([p], NOW + 15_000)).toBe(p);
  });

  it("baştaki öğe beklerken arkadakiler öne geçmez (sıra korunur)", () => {
    const head = item({ nextAttemptAt: NOW + 60_000 });
    const tail = item({ studentId: 2 });
    expect(nextDue([head, tail], NOW)).toBeNull();
  });
});

describe("ekran yardımcıları", () => {
  const rows = [
    { studentId: 1, studentFullName: "Can", status: "NONE" },
    { studentId: 2, studentFullName: "Ece", status: "NONE" },
    { studentId: 3, studentFullName: "Mert", status: "BOARDED" },
  ];

  it("bekleyen kayıtlar satıra iyimser durum + queued olarak uygulanır", () => {
    const b = item({ studentId: 1, type: "BOARDING" });
    const a = item({ studentId: 2, type: "ABSENCE" });
    const out = applyOutboxToRows(rows, [b, a]);
    expect(out[0]).toEqual({ ...rows[0], status: "BOARDED", queued: { type: "BOARDING", recordedAt: b.recordedAt, clientEventId: b.clientEventId } });
    expect(out[1].status).toBe("ABSENT");
    expect(out[2]).toBe(rows[2]);
    expect(rows[0].status).toBe("NONE"); // giriş değişmez
  });

  it("biniş + iniş sırayla → DROPPED_OFF, queued son öğe", () => {
    const b = item({ studentId: 1, type: "BOARDING" });
    const d = item({ studentId: 1, type: "DROPOFF" });
    const out = applyOutboxToRows(rows, [b, d]);
    expect(out[0].status).toBe("DROPPED_OFF");
    expect(out[0].queued.clientEventId).toBe(d.clientEventId);
  });

  it("'gönderilemedi' öğeler ve listede olmayan öğrenciler uygulanmaz", () => {
    const out = applyOutboxToRows(rows, [item({ studentId: 1, state: "failed" }), item({ studentId: 99 })]);
    expect(out).toEqual(rows);
    expect(out[0]).not.toHaveProperty("queued");
  });

  it("boş/undefined girişler", () => {
    expect(applyOutboxToRows(undefined, [item()])).toEqual([]);
    expect(applyOutboxToRows(rows, [])).toBe(rows);
  });

  it("applySentToRows yalnız o öğrencinin durumunu günceller", () => {
    const out = applySentToRows(rows, item({ studentId: 2, type: "ABSENCE" }));
    expect(out.map((r) => r.status)).toEqual(["NONE", "ABSENT", "BOARDED"]);
    expect(applySentToRows(undefined, item())).toBeUndefined();
  });
});

describe("değişiklik bildirimi", () => {
  it("her yazımda aboneler çağrılır; abonelik kaldırılabilir; hatalı dinleyici diğerlerini engellemez", () => {
    const bad = vi.fn(() => {
      throw new Error("x");
    });
    const good = vi.fn();
    const offBad = subscribeOutbox(bad);
    const offGood = subscribeOutbox(good);
    enqueueItem(1, 7, item());
    expect(bad).toHaveBeenCalled();
    expect(good).toHaveBeenCalled();
    const calls = good.mock.calls.length;
    offBad();
    offGood();
    emitChange();
    removeItem(1, 7, "yok");
    expect(good.mock.calls.length).toBe(calls);
  });
});
