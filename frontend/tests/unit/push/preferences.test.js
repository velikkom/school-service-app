import { describe, it, expect } from "vitest";
import { applyPreferenceChange, toPreferenceRows } from "@/features/push/lib/preferences";

const API_LIST = [
  { category: "REMINDER", pushEnabled: true, locked: false },
  { category: "OPERATIONS", pushEnabled: true, locked: true },
  { category: "TRIP_STATUS", pushEnabled: true, locked: false },
  { category: "APPROACH", pushEnabled: false, locked: false },
  { category: "ATTENDANCE", pushEnabled: true, locked: false },
  { category: "REQUESTS", pushEnabled: true, locked: false },
  { category: "ANNOUNCEMENT", pushEnabled: true, locked: false },
];

describe("toPreferenceRows", () => {
  it("§28 kategori sırasına dizer, etiket/simge/ton ekler", () => {
    const rows = toPreferenceRows(API_LIST);
    expect(rows.map((r) => r.category)).toEqual(["TRIP_STATUS", "APPROACH", "ATTENDANCE", "OPERATIONS", "REQUESTS", "ANNOUNCEMENT", "REMINDER"]);
    expect(rows[0]).toEqual({ category: "TRIP_STATUS", label: "Sefer durumu", icon: "pi-car", tone: "brand", locked: false, pushEnabled: true });
    expect(rows.find((r) => r.category === "APPROACH").pushEnabled).toBe(false);
    expect(rows.find((r) => r.category === "OPERATIONS")).toMatchObject({ locked: true, pushEnabled: true, label: "Operasyon" });
  });

  it("OTHER, bilinmeyen ve bozuk öğeler atlanır", () => {
    const rows = toPreferenceRows([
      { category: "OTHER", pushEnabled: true },
      { category: "NOPE", pushEnabled: true },
      { category: "approach", pushEnabled: true },
      null,
      {},
      { category: "APPROACH", pushEnabled: true, locked: false },
    ]);
    expect(rows.map((r) => r.category)).toEqual(["APPROACH"]);
  });

  it("kilitli kategori her zaman açık gösterilir; pushEnabled yoksa açık sayılır", () => {
    const rows = toPreferenceRows([
      { category: "OPERATIONS", pushEnabled: false, locked: true },
      { category: "REMINDER" },
    ]);
    expect(rows.find((r) => r.category === "OPERATIONS").pushEnabled).toBe(true);
    expect(rows.find((r) => r.category === "REMINDER")).toMatchObject({ pushEnabled: true, locked: false });
  });

  it("liste değilse boş", () => {
    expect(toPreferenceRows(undefined)).toEqual([]);
    expect(toPreferenceRows(null)).toEqual([]);
    expect(toPreferenceRows({ items: [] })).toEqual([]);
  });
});

describe("applyPreferenceChange", () => {
  it("yalnız hedef kategoriyi değiştirir, girdiyi bozmaz", () => {
    const copy = structuredClone(API_LIST);
    const next = applyPreferenceChange(API_LIST, "APPROACH", true);
    expect(next.find((i) => i.category === "APPROACH").pushEnabled).toBe(true);
    expect(next.filter((i) => i.category !== "APPROACH")).toEqual(API_LIST.filter((i) => i.category !== "APPROACH"));
    expect(API_LIST).toEqual(copy);
  });

  it("değer boolean'a çevrilir", () => {
    expect(applyPreferenceChange(API_LIST, "REMINDER", 0).find((i) => i.category === "REMINDER").pushEnabled).toBe(false);
  });

  it("kilitli kategori değişmez", () => {
    expect(applyPreferenceChange(API_LIST, "OPERATIONS", false).find((i) => i.category === "OPERATIONS").pushEnabled).toBe(true);
  });

  it("liste değilse boş dizi", () => {
    expect(applyPreferenceChange(undefined, "APPROACH", false)).toEqual([]);
  });
});
