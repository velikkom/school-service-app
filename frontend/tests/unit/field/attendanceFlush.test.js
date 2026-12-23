import { beforeEach, describe, expect, it, vi } from "vitest";
import { __resetFlushState, flushOutbox } from "@/features/trips/lib/attendanceFlush";
import { OUTBOX_MAX, readOutbox, writeOutbox } from "@/features/trips/lib/attendanceOutbox";

const NOW = Date.parse("2026-12-21T06:30:00.000Z");
let seq = 0;
function item(extra = {}) {
  seq += 1;
  return {
    clientEventId: `00000000-0000-4000-8000-${String(seq).padStart(12, "0")}`,
    type: "BOARDING",
    tripId: 7,
    studentId: seq,
    recordedAt: "2026-12-21T06:30:00.000Z",
    state: "pending",
    attempts: 0,
    nextAttemptAt: null,
    ...extra,
  };
}

const apiError = (status, error, message = `HTTP ${status}`) => Object.assign(new Error(message), { status, error });

function flush(extra = {}) {
  return flushOutbox({ userId: 1, tripId: 7, now: () => NOW, isOnline: () => true, storage: localStorage, ...extra });
}

beforeEach(() => {
  localStorage.clear();
  __resetFlushState();
  seq = 0;
});

describe("flushOutbox", () => {
  it("öğeleri sırayla (FIFO) tek tek gönderir ve başarılıları siler", async () => {
    const items = [item(), item({ type: "DROPOFF", studentId: 1 }), item({ type: "ABSENCE" })];
    writeOutbox(1, 7, items);
    const order = [];
    const send = vi.fn(async (it) => {
      order.push(it.clientEventId);
      return { id: order.length };
    });
    const onSent = vi.fn();
    const res = await flush({ send, onSent });
    expect(order).toEqual(items.map((x) => x.clientEventId));
    expect(res.sent.map((x) => x.clientEventId)).toEqual(order);
    expect(res.failed).toEqual([]);
    expect(res.stoppedBy).toBeNull();
    expect(onSent).toHaveBeenCalledTimes(3);
    expect(onSent.mock.calls[0][1]).toEqual({ id: 1 });
    expect(readOutbox(1, 7)).toEqual([]);
    expect(localStorage.getItem("ssp.attq.1.7")).toBeNull();
  });

  it.each([
    ["ağ hatası", new TypeError("Failed to fetch")],
    ["status 0", apiError(0)],
    ["500", apiError(500)],
    ["503", apiError(503)],
    ["408", apiError(408)],
    ["429", apiError(429)],
    ["401", apiError(401)],
    ["409 CONCURRENT_CONFLICT", apiError(409, "CONCURRENT_CONFLICT")],
  ])("geçici hata (%s): öğe kalır, backoff uygulanır, tur durur", async (_label, err) => {
    const [a, b] = [item(), item()];
    writeOutbox(1, 7, [a, b]);
    const send = vi.fn().mockRejectedValue(err);
    const onFailed = vi.fn();
    const res = await flush({ send, onFailed });
    expect(send).toHaveBeenCalledTimes(1);
    expect(res.stoppedBy.clientEventId).toBe(a.clientEventId);
    expect(res.sent).toEqual([]);
    expect(res.failed).toEqual([]);
    expect(onFailed).not.toHaveBeenCalled();
    const [qa, qb] = readOutbox(1, 7);
    expect(qa).toMatchObject({ clientEventId: a.clientEventId, state: "pending", attempts: 1, nextAttemptAt: NOW + 15_000 });
    expect(qb).toEqual(b);
  });

  it.each([
    // "recordedAt gelecekte olamaz." artık önce yeniden damgalanır (Sprint 13 F2; ayrı testler aşağıda).
    ["400", apiError(400, "BAD_REQUEST", "studentId bu sefere atanmış değil.")],
    ["403", apiError(403, "FORBIDDEN", "Yetki yok")],
    ["404", apiError(404, "NOT_FOUND", "Sefer bulunamadı")],
    ["409 CONFLICT", apiError(409, "CONFLICT", "Yoklama yalnızca yoldaki (başlamış) seferde girilebilir.")],
  ])("kalıcı hata (%s): öğe 'gönderilemedi' olur, tur sonraki öğeyle sürer", async (_label, err) => {
    const [a, b] = [item(), item()];
    writeOutbox(1, 7, [a, b]);
    const send = vi.fn().mockRejectedValueOnce(err).mockResolvedValueOnce({ id: 1 });
    const onFailed = vi.fn();
    const res = await flush({ send, onFailed });
    expect(send).toHaveBeenCalledTimes(2);
    expect(res.failed).toHaveLength(1);
    expect(res.failed[0]).toMatchObject({ clientEventId: a.clientEventId, error: { status: err.status, message: err.message } });
    expect(res.sent.map((x) => x.clientEventId)).toEqual([b.clientEventId]);
    expect(onFailed).toHaveBeenCalledWith(expect.objectContaining({ clientEventId: a.clientEventId }), err);
    expect(readOutbox(1, 7)).toEqual([
      expect.objectContaining({ clientEventId: a.clientEventId, state: "failed", error: { status: err.status, message: err.message } }),
    ]);
  });

  it("'gönderilemedi' öğeler tekrar gönderilmez", async () => {
    writeOutbox(1, 7, [item({ state: "failed", error: { status: 400, message: "x" } })]);
    const send = vi.fn();
    const res = await flush({ send, force: true });
    expect(send).not.toHaveBeenCalled();
    expect(res.sent).toEqual([]);
    expect(readOutbox(1, 7)).toHaveLength(1);
  });

  it("backoff süresi dolmadan zorlanmayan tur göndermez; force ya da süre dolunca gönderir", async () => {
    const a = item({ attempts: 1, nextAttemptAt: NOW + 15_000 });
    writeOutbox(1, 7, [a]);
    const send = vi.fn().mockResolvedValue({});
    expect((await flush({ send })).sent).toEqual([]);
    expect(send).not.toHaveBeenCalled();

    expect((await flush({ send, now: () => NOW + 15_000 })).sent).toHaveLength(1);
    writeOutbox(1, 7, [a]);
    expect((await flush({ send, force: true })).sent).toHaveLength(1);
    expect(send).toHaveBeenCalledTimes(2);
  });

  it("ikinci geçici hatada backoff ikiye katlanır", async () => {
    writeOutbox(1, 7, [item()]);
    const send = vi.fn().mockRejectedValue(apiError(503));
    await flush({ send });
    await flush({ send, force: true, now: () => NOW + 1_000 });
    const [q] = readOutbox(1, 7);
    expect(q.attempts).toBe(2);
    expect(q.nextAttemptAt).toBe(NOW + 1_000 + 30_000);
  });

  it("çevrimdışıyken hiçbir şey göndermez", async () => {
    writeOutbox(1, 7, [item()]);
    const send = vi.fn();
    const res = await flush({ send, isOnline: () => false, force: true });
    expect(send).not.toHaveBeenCalled();
    expect(res).toEqual({ sent: [], failed: [], stoppedBy: null });
    expect(readOutbox(1, 7)).toHaveLength(1);
  });

  it("gönderim sırasında bağlantı düşerse 400 bile kalıcı sayılmaz (sırada kalır)", async () => {
    writeOutbox(1, 7, [item()]);
    let online = true;
    const send = vi.fn(async () => {
      online = false;
      throw apiError(400);
    });
    const res = await flush({ send, isOnline: () => online });
    expect(res.failed).toEqual([]);
    expect(readOutbox(1, 7)[0]).toMatchObject({ state: "pending", attempts: 1 });
  });

  it("başka kullanıcının kuyruğu okunmaz / gönderilmez", async () => {
    const mine = item();
    const theirs = item();
    writeOutbox(1, 7, [mine]);
    writeOutbox(2, 7, [theirs]);
    const send = vi.fn().mockResolvedValue({});
    await flush({ send });
    expect(send).toHaveBeenCalledTimes(1);
    expect(send.mock.calls[0][0].clientEventId).toBe(mine.clientEventId);
    expect(readOutbox(2, 7)).toEqual([theirs]);
  });

  it("aynı kullanıcı+sefer için eşzamanlı çağrılar tek turu paylaşır (çift gönderim yok)", async () => {
    writeOutbox(1, 7, [item(), item()]);
    let release;
    const gate = new Promise((r) => {
      release = r;
    });
    const send = vi.fn(async () => {
      await gate;
      return {};
    });
    const p1 = flush({ send });
    const p2 = flush({ send });
    release();
    const [r1, r2] = await Promise.all([p1, p2]);
    expect(send).toHaveBeenCalledTimes(2);
    expect(r1).toBe(r2);
    expect(readOutbox(1, 7)).toEqual([]);
  });

  it("çalışan tur varken zorlanan çağrı turu bekler, sonra kalanları gönderir", async () => {
    const a = item();
    writeOutbox(1, 7, [a]);
    let release;
    const gate = new Promise((r) => {
      release = r;
    });
    const sent = [];
    const send = vi.fn(async (it) => {
      if (it.clientEventId === a.clientEventId) await gate;
      sent.push(it.clientEventId);
      return {};
    });
    const p1 = flush({ send });
    // İlk tur beklerken yeni kayıt eklenir; zorlanan ikinci çağrı ilk turdan sonra onu da gönderir.
    const b = item();
    writeOutbox(1, 7, [...readOutbox(1, 7), b]);
    const p2 = flush({ send, force: true });
    release();
    await Promise.all([p1, p2]);
    expect(new Set(sent)).toEqual(new Set([a.clientEventId, b.clientEventId]));
    expect(sent.filter((x) => x === a.clientEventId)).toHaveLength(1);
    expect(readOutbox(1, 7)).toEqual([]);
  });

  it("userId/tripId/depo yoksa boş sonuç", async () => {
    const send = vi.fn();
    expect(await flushOutbox({ userId: null, tripId: 7, send })).toEqual({ sent: [], failed: [], stoppedBy: null });
    expect(await flushOutbox({ userId: 1, tripId: null, send })).toEqual({ sent: [], failed: [], stoppedBy: null });
    expect(send).not.toHaveBeenCalled();
  });

  describe("saat kayması (400 'recordedAt gelecekte olamaz.', Sprint 13 F2)", () => {
    const future = () => apiError(400, "BAD_REQUEST", "recordedAt gelecekte olamaz.");
    const RESTAMPED = "2026-12-21T06:25:00.000Z";

    it("öğe bir kez yeniden damgalanır ve hemen tekrar gönderilir", async () => {
      const [a, b] = [item(), item()];
      writeOutbox(1, 7, [a, b]);
      const send = vi.fn().mockRejectedValueOnce(future()).mockResolvedValue({ id: 1 });
      const restamp = vi.fn(() => RESTAMPED);
      const onFailed = vi.fn();
      const res = await flush({ send, restamp, onFailed });
      expect(restamp).toHaveBeenCalledTimes(1);
      expect(restamp).toHaveBeenCalledWith(a.recordedAt);
      expect(send).toHaveBeenCalledTimes(3);
      expect(send.mock.calls[0][0].recordedAt).toBe(a.recordedAt);
      expect(send.mock.calls[1][0]).toMatchObject({ clientEventId: a.clientEventId, recordedAt: RESTAMPED, restamped: true });
      expect(send.mock.calls[2][0].clientEventId).toBe(b.clientEventId);
      expect(res.sent.map((x) => x.clientEventId)).toEqual([a.clientEventId, b.clientEventId]);
      expect(res.failed).toEqual([]);
      expect(onFailed).not.toHaveBeenCalled();
      expect(readOutbox(1, 7)).toEqual([]);
    });

    it("yeniden damgalamadan sonra da aynı hata gelirse öğe 'gönderilemedi' olur, tur sürer", async () => {
      const [a, b] = [item(), item()];
      writeOutbox(1, 7, [a, b]);
      const send = vi.fn().mockRejectedValueOnce(future()).mockRejectedValueOnce(future()).mockResolvedValue({});
      const restamp = vi.fn(() => RESTAMPED);
      const res = await flush({ send, restamp });
      expect(restamp).toHaveBeenCalledTimes(1);
      expect(send).toHaveBeenCalledTimes(3);
      expect(res.failed).toHaveLength(1);
      expect(res.failed[0].clientEventId).toBe(a.clientEventId);
      expect(res.sent.map((x) => x.clientEventId)).toEqual([b.clientEventId]);
      expect(readOutbox(1, 7)).toEqual([
        expect.objectContaining({ clientEventId: a.clientEventId, state: "failed", recordedAt: RESTAMPED, restamped: true }),
      ]);
    });

    it("daha önce yeniden damgalanmış öğe (restamped) tekrar damgalanmaz", async () => {
      writeOutbox(1, 7, [item({ restamped: true })]);
      const send = vi.fn().mockRejectedValue(future());
      const restamp = vi.fn(() => RESTAMPED);
      const res = await flush({ send, restamp });
      expect(restamp).not.toHaveBeenCalled();
      expect(send).toHaveBeenCalledTimes(1);
      expect(res.failed).toHaveLength(1);
    });

    it("depo yazılamasa bile aynı turda en çok bir kez yeniden damgalanır; döngü sınırlıdır", async () => {
      writeOutbox(1, 7, [item()]);
      const spy = vi.spyOn(Storage.prototype, "setItem").mockImplementation(() => {
        throw new Error("quota");
      });
      const send = vi.fn().mockRejectedValue(future());
      const restamp = vi.fn(() => RESTAMPED);
      try {
        await flush({ send, restamp });
      } finally {
        spy.mockRestore();
      }
      expect(restamp).toHaveBeenCalledTimes(1);
      // markFailed da yazılamadığı için öğe "pending" kalır; tur döngü sınırında (2*OUTBOX_MAX+1) biter.
      expect(send.mock.calls.length).toBeLessThanOrEqual(2 * OUTBOX_MAX + 1);
    });

    it("varsayılan restamp sunucu saatine göre damgalar (serverClock)", async () => {
      const a = item({ recordedAt: "2026-12-21T06:30:00.000Z" });
      writeOutbox(1, 7, [a]);
      const send = vi.fn().mockRejectedValueOnce(future()).mockResolvedValue({});
      await flush({ send });
      expect(send).toHaveBeenCalledTimes(2);
      expect(typeof send.mock.calls[1][0].recordedAt).toBe("string");
      expect(Number.isFinite(Date.parse(send.mock.calls[1][0].recordedAt))).toBe(true);
      expect(send.mock.calls[1][0].restamped).toBe(true);
    });
  });
});
