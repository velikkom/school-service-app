import { describe, it, expect } from "vitest";
import {
  CATEGORY_META,
  NOTIFICATION_CATEGORIES,
  categoryFilterOptions,
  categoryMeta,
  filterByCategory,
  normalizeCategory,
  safeInternalLink,
} from "@/features/notifications/lib/categoryMeta";

describe("categoryMeta (API §28)", () => {
  it("sözleşmedeki 8 kategorinin hepsi tanımlı ve meta eksiksiz", () => {
    expect(NOTIFICATION_CATEGORIES).toEqual([
      "TRIP_STATUS",
      "APPROACH",
      "ATTENDANCE",
      "OPERATIONS",
      "REQUESTS",
      "ANNOUNCEMENT",
      "REMINDER",
      "OTHER",
    ]);
    for (const c of NOTIFICATION_CATEGORIES) {
      expect(CATEGORY_META[c].icon).toMatch(/^pi-/);
      expect(CATEGORY_META[c].label).toBeTruthy();
      expect(CATEGORY_META[c].tone).toBeTruthy();
    }
    expect(Object.isFrozen(CATEGORY_META)).toBe(true);
  });

  it("normalizeCategory bilinmeyen/eksik değeri OTHER yapar", () => {
    expect(normalizeCategory("APPROACH")).toBe("APPROACH");
    expect(normalizeCategory(undefined)).toBe("OTHER");
    expect(normalizeCategory(null)).toBe("OTHER");
    expect(normalizeCategory("")).toBe("OTHER");
    expect(normalizeCategory("approach")).toBe("OTHER");
    expect(normalizeCategory("NEW_FUTURE_CATEGORY")).toBe("OTHER");
    expect(normalizeCategory("toString")).toBe("OTHER");
    expect(normalizeCategory("__proto__")).toBe("OTHER");
    expect(normalizeCategory(42)).toBe("OTHER");
  });

  it("categoryMeta bilinmeyende OTHER metasını döner", () => {
    expect(categoryMeta("TRIP_STATUS").label).toBe("Sefer durumu");
    expect(categoryMeta("???")).toBe(CATEGORY_META.OTHER);
    expect(categoryMeta(undefined).icon).toBe("pi-bell");
  });

  describe("safeInternalLink", () => {
    it.each([["/servisim"], ["/seferler/28"], ["/bildirimler?x=1#a"], ["/"]])("uygulama içi yol kabul: %s", (l) => {
      expect(safeInternalLink(l)).toBe(l);
    });

    it("baştaki/sondaki boşluk kırpılır", () => {
      expect(safeInternalLink("  /servisim  ")).toBe("/servisim");
    });

    it.each([
      ["//evil.example"],
      ["//evil.example/path"],
      ["/\\evil.example"],
      ["/\\x"],
      ["https://evil.example"],
      ["http://localhost:3000/servisim"],
      ["javascript:alert(1)"],
      ["JAVASCRIPT:alert(1)"],
      ["data:text/html,hi"],
      ["servisim"],
      ["../seferler"],
      [" //evil.example"],
      ["/servis im"],
      ["/servisim\nhttps://evil"],
      ["/a\tb"],
      ["/a\u0000b"],
      ["/a\u007fb"],
      [""],
      ["   "],
    ])("reddedilir: %j", (l) => {
      expect(safeInternalLink(l)).toBeNull();
    });

    it.each([[null], [undefined], [42], [{}], [["/servisim"]]])("string olmayan reddedilir: %j", (l) => {
      expect(safeInternalLink(l)).toBeNull();
    });
  });

  it("categoryFilterOptions: önce ALL, sonra tüm kategoriler etiket ve simgeyle", () => {
    const opts = categoryFilterOptions();
    expect(opts[0]).toEqual({ value: "ALL", label: "Tüm kategoriler" });
    expect(opts.slice(1).map((o) => o.value)).toEqual(NOTIFICATION_CATEGORIES);
    expect(opts[1]).toEqual({ value: "TRIP_STATUS", label: "Sefer durumu", icon: "pi-car" });
  });

  it("filterByCategory: ALL/boş hepsi, kategori eşleşmesi, eski kayıt OTHER", () => {
    const items = [
      { id: 1, category: "TRIP_STATUS" },
      { id: 2 },
      { id: 3, category: "UNKNOWN" },
      { id: 4, category: "OPERATIONS" },
    ];
    expect(filterByCategory(items, "ALL")).toBe(items);
    expect(filterByCategory(items, undefined)).toBe(items);
    expect(filterByCategory(items, "")).toBe(items);
    expect(filterByCategory(items, "TRIP_STATUS").map((n) => n.id)).toEqual([1]);
    expect(filterByCategory(items, "OTHER").map((n) => n.id)).toEqual([2, 3]);
    expect(filterByCategory(items, "APPROACH")).toEqual([]);
    expect(filterByCategory(null, "ALL")).toEqual([]);
    expect(filterByCategory(undefined, "OTHER")).toEqual([]);
    expect(filterByCategory([null, { id: 5 }], "OTHER")).toEqual([null, { id: 5 }]);
  });
});
