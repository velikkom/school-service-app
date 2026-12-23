import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { http } from "@/lib/http/client";
import { __resetServerClock, clockOffsetMs, hasServerClock } from "@/lib/time/serverClock";

const T = Date.UTC(2026, 11, 23, 8, 0, 0);

function response(status, body, headers = {}) {
  return {
    status,
    ok: status >= 200 && status < 300,
    headers: new Headers(headers),
    text: async () => (body == null ? "" : JSON.stringify(body)),
  };
}

beforeEach(() => {
  __resetServerClock();
  vi.spyOn(Date, "now").mockImplementation(() => T);
});

afterEach(() => {
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

describe("http client — sunucu Date başlığı (Sprint 13 F2)", () => {
  it("başarılı yanıtın Date başlığı saat farkı olarak kaydedilir", async () => {
    vi.stubGlobal("fetch", vi.fn(async () => response(200, { ok: true }, { date: new Date(T - 300_000).toUTCString() })));
    await expect(http.get("/x")).resolves.toEqual({ ok: true });
    expect(hasServerClock()).toBe(true);
    expect(clockOffsetMs()).toBe(-299_500);
  });

  it("hata yanıtının (400 'recordedAt gelecekte olamaz.') Date başlığı da kaydedilir, hata yine fırlatılır", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn(async () =>
        response(400, { status: 400, error: "BAD_REQUEST", message: "recordedAt gelecekte olamaz." }, { date: new Date(T - 120_000).toUTCString() })
      )
    );
    await expect(http.post("/tracking/trips/7/locations", {})).rejects.toMatchObject({ status: 400, message: "recordedAt gelecekte olamaz." });
    expect(clockOffsetMs()).toBe(-119_500);
  });

  it("Date başlığı yoksa ölçüm yapılmaz ve istek etkilenmez", async () => {
    vi.stubGlobal("fetch", vi.fn(async () => response(200, { a: 1 })));
    await expect(http.get("/x")).resolves.toEqual({ a: 1 });
    expect(hasServerClock()).toBe(false);
    expect(clockOffsetMs()).toBe(0);
  });

  it("headers nesnesi olmayan yanıt isteği bozmaz", async () => {
    vi.stubGlobal("fetch", vi.fn(async () => ({ status: 200, ok: true, text: async () => "{\"a\":2}" })));
    await expect(http.get("/x")).resolves.toEqual({ a: 2 });
    expect(hasServerClock()).toBe(false);
  });

  it("ağ hatasında ölçüm yapılmaz (status 0 ApiError)", async () => {
    vi.stubGlobal("fetch", vi.fn(async () => {
      throw new TypeError("Failed to fetch");
    }));
    await expect(http.get("/x")).rejects.toMatchObject({ status: 0 });
    expect(hasServerClock()).toBe(false);
  });
});
