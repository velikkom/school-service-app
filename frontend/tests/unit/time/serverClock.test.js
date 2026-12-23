import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import {
  DEADBAND_MS,
  MAX_RTT_MS,
  __resetServerClock,
  clockOffsetMs,
  hasServerClock,
  isFutureRecordedAtError,
  recordServerDate,
  restampIso,
  serverNow,
  toServerTime,
} from "@/lib/time/serverClock";

// Saniye sınırında bir an: Date başlığı saniye çözünürlüklüdür (aşağı yuvarlanır).
const T = Date.UTC(2026, 11, 23, 8, 0, 0);
const header = (ms) => new Date(ms).toUTCString();

beforeEach(() => {
  __resetServerClock();
  vi.spyOn(Date, "now").mockImplementation(() => T);
});

afterEach(() => {
  vi.restoreAllMocks();
});

describe("sabitler", () => {
  it("ölü bölge 2 sn, en çok gidiş-dönüş 10 sn", () => {
    expect(DEADBAND_MS).toBe(2_000);
    expect(MAX_RTT_MS).toBe(10_000);
  });
});

describe("recordServerDate — Date başlığından saat farkı", () => {
  it("ölçüm yokken fark 0, serverNow = Date.now", () => {
    expect(clockOffsetMs()).toBe(0);
    expect(hasServerClock()).toBe(false);
    expect(serverNow()).toBe(T);
  });

  it("telefon 5 dk ileride: fark ≈ −5 dk (+500 ms yuvarlama düzeltmesi, gidiş-dönüş ortası)", () => {
    // istek T-200'de çıktı, yanıt T+200'de geldi → orta an T; sunucu başlığı T−5dk.
    expect(recordServerDate(header(T - 300_000), T - 200, T + 200)).toBe(true);
    expect(clockOffsetMs()).toBe(-300_000 + 500);
    expect(hasServerClock()).toBe(true);
    expect(serverNow()).toBe(T - 299_500);
  });

  it("telefon geride: pozitif fark", () => {
    expect(recordServerDate(header(T + 60_000), T, T)).toBe(true);
    expect(clockOffsetMs()).toBe(60_500);
  });

  it("|fark| < 2 sn ölü bölgede 0 kabul edilir (ölçüm yine kabul)", () => {
    expect(recordServerDate(header(T + 1_000), T, T)).toBe(true); // ham 1500
    expect(clockOffsetMs()).toBe(0);
    expect(hasServerClock()).toBe(true);
    expect(recordServerDate(header(T - 2_000), T, T)).toBe(true); // ham −1500
    expect(clockOffsetMs()).toBe(0);
  });

  it("ölü bölge sınırı: |ham| = 2 sn uygulanır", () => {
    expect(recordServerDate(header(T + 1_000), T - 1_000, T - 1_000)).toBe(true); // ham 2500
    expect(clockOffsetMs()).toBe(2_500);
    __resetServerClock();
    expect(recordServerDate(header(T - 3_000), T - 500, T - 500)).toBe(true); // ham −3000+500+500 = −2000
    expect(clockOffsetMs()).toBe(-2_000);
  });

  it("gidiş-dönüş ≥ 10 sn ise ölçüm yok sayılır, önceki fark korunur", () => {
    recordServerDate(header(T - 300_000), T, T);
    const before = clockOffsetMs();
    expect(recordServerDate(header(T + 600_000), T, T + MAX_RTT_MS)).toBe(false);
    expect(clockOffsetMs()).toBe(before);
    // 10 sn'nin hemen altı kabul edilir
    expect(recordServerDate(header(T + 600_000), T, T + MAX_RTT_MS - 1)).toBe(true);
    expect(clockOffsetMs()).not.toBe(before);
  });

  it("negatif gidiş-dönüş, eksik/geçersiz başlık ya da zaman reddedilir", () => {
    expect(recordServerDate(header(T), T + 10, T)).toBe(false);
    expect(recordServerDate(null, T, T)).toBe(false);
    expect(recordServerDate(undefined, T, T)).toBe(false);
    expect(recordServerDate("", T, T)).toBe(false);
    expect(recordServerDate("not a date", T, T)).toBe(false);
    expect(recordServerDate(header(T), NaN, T)).toBe(false);
    expect(recordServerDate(header(T), T, undefined)).toBe(false);
    expect(hasServerClock()).toBe(false);
    expect(clockOffsetMs()).toBe(0);
  });

  it("her yeni ölçüm farkı günceller (telefon saati düzeltilince sıfıra döner)", () => {
    recordServerDate(header(T - 300_000), T, T);
    expect(clockOffsetMs()).toBe(-299_500);
    recordServerDate(header(T), T, T);
    expect(clockOffsetMs()).toBe(0);
  });
});

describe("toServerTime / restampIso", () => {
  it("fark yokken aynen döner, ama 'şimdi'den ileri olamaz", () => {
    expect(toServerTime(T - 5_000)).toBe(T - 5_000);
    expect(toServerTime(T + 60_000)).toBe(T);
  });

  it("farkı uygular ve sonucu serverNow ile sınırlar", () => {
    recordServerDate(header(T - 300_000), T, T); // fark −299 500
    expect(toServerTime(T)).toBe(T - 299_500);
    expect(toServerTime(T - 10_000)).toBe(T - 309_500);
    recordServerDate(header(T + 60_000), T, T); // fark +60 500
    expect(toServerTime(T - 10_000)).toBe(T + 50_500);
    expect(toServerTime(T + 30_000)).toBe(T + 60_500); // serverNow ile sınırlı
  });

  it("geçersiz giriş → serverNow", () => {
    recordServerDate(header(T - 300_000), T, T);
    expect(toServerTime(NaN)).toBe(serverNow());
    expect(toServerTime(undefined)).toBe(serverNow());
  });

  it("restampIso ISO metnini güncel farkla yeniden damgalar; geçersiz metin → şimdi", () => {
    expect(restampIso(new Date(T - 1_000).toISOString())).toBe(new Date(T - 1_000).toISOString());
    recordServerDate(header(T - 300_000), T, T);
    expect(restampIso(new Date(T).toISOString())).toBe(new Date(T - 299_500).toISOString());
    expect(restampIso("bozuk")).toBe(new Date(T - 299_500).toISOString());
  });
});

describe("isFutureRecordedAtError", () => {
  it("400 + 'gelecekte olamaz' metni (mesaj ya da alan hatası)", () => {
    expect(isFutureRecordedAtError({ status: 400, message: "recordedAt gelecekte olamaz." })).toBe(true);
    expect(isFutureRecordedAtError({ status: 400, message: "Doğrulama hatası", fieldErrors: [{ field: "recordedAt", message: "recordedAt gelecekte olamaz." }] })).toBe(true);
    expect(isFutureRecordedAtError({ status: 400, message: "RECORDEDAT GELECEKTE OLAMAZ" })).toBe(true);
  });

  it("başka durum kodu ya da başka 400 metni değildir", () => {
    expect(isFutureRecordedAtError({ status: 409, message: "recordedAt gelecekte olamaz." })).toBe(false);
    expect(isFutureRecordedAtError({ status: 422, message: "recordedAt gelecekte olamaz." })).toBe(false);
    expect(isFutureRecordedAtError({ status: 400, message: "studentId zorunlu" })).toBe(false);
    expect(isFutureRecordedAtError({ status: 400, fieldErrors: [null, { message: 5 }] })).toBe(false);
    expect(isFutureRecordedAtError({ status: 400 })).toBe(false);
    expect(isFutureRecordedAtError(null)).toBe(false);
    expect(isFutureRecordedAtError(undefined)).toBe(false);
  });
});
